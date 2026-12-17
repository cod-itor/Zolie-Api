package com.example.zolieapi.service.impl;

import com.example.zolieapi.dto.response.InterestResponse;
import com.example.zolieapi.dto.response.OnboardingSuggestionsResponse;
import com.example.zolieapi.dto.response.SuggestionGroupResponse;
import com.example.zolieapi.dto.response.SuggestionItemResponse;
import com.example.zolieapi.dto.response.SuggestionsResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.mapper.UserMapper;
import com.example.zolieapi.model.Interest;
import com.example.zolieapi.model.User;
import com.example.zolieapi.model.enums.AccountType;
import com.example.zolieapi.repository.DiscoveryRepository;
import com.example.zolieapi.repository.InterestRepository;
import com.example.zolieapi.repository.SuggestionRepository;
import com.example.zolieapi.repository.SuggestionRepository.CreatorRow;
import com.example.zolieapi.repository.SuggestionRepository.SourceRow;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.service.SuggestionService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SuggestionServiceImpl implements SuggestionService {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;
    private static final int SOURCE_SIZE = 50;
    private static final int GROUP_SIZE = 6;
    private static final int POPULAR_GROUP_SIZE = 9;
    private static final int FALLBACK_INTERESTS = 6;
    private static final int POPULAR_IN_CITY = 5;
    private static final int POPULAR_ON_ZOLIE = 100;
    private static final double VERIFIED_BOOST = 0.3;
    private static final String INTO = "Into ";
    private static final String CITY_SEPARATOR = " · ";

    private static final String FOLLOWS_YOU = "follows_you";
    private static final String MUTUAL = "mutual";
    private static final String INTEREST = "interest";
    private static final String NEARBY = "nearby";
    private static final String POPULAR = "popular";

    private final SuggestionRepository suggestionRepository;
    private final DiscoveryRepository discoveryRepository;
    private final InterestRepository interestRepository;
    private final UserMapper userMapper;
    private final UserRepository userRepository;

    @Override
    @Transactional(readOnly = true)
    public SuggestionsResponse suggestPeople(UUID viewerId, Integer limit) {
        int size = limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(limit, MAX_LIMIT));
        Map<UUID, Candidate> candidates = new LinkedHashMap<>();
        collect(candidates, suggestionRepository.findFollowingMe(viewerId, SOURCE_SIZE),
                row -> new Candidate(row.getUserId(), 5.0, FOLLOWS_YOU, "Follows you", null, 0));
        collect(candidates, suggestionRepository.findFriendsOfFriends(viewerId, SOURCE_SIZE),
                row -> new Candidate(row.getUserId(), 3.0 + Math.log(row.getTotal()), MUTUAL,
                        followedBy(row.getLabel(), row.getTotal()), row.getLabel(), row.getTotal()));
        collect(candidates, suggestionRepository.findSharedInterests(viewerId, SOURCE_SIZE),
                row -> new Candidate(row.getUserId(), 1.0 + 0.5 * row.getTotal(), INTEREST,
                        INTO + row.getLabel(), null, 0));
        collect(candidates, suggestionRepository.findPopularInMyCity(viewerId, SOURCE_SIZE),
                row -> new Candidate(row.getUserId(), 1.5, NEARBY,
                        (row.getTotal() >= POPULAR_IN_CITY ? "Popular in " : "Also in ") + row.getLabel(), null, 0));
        collect(candidates, suggestionRepository.findActiveCreators(viewerId, SOURCE_SIZE),
                row -> row.getTotal() >= POPULAR_ON_ZOLIE
                        ? new Candidate(row.getUserId(), 0.8, POPULAR, "Popular on Zolie", null, 0)
                        : new Candidate(row.getUserId(), 0.5, POPULAR, "Recently active", null, 0));
        if (candidates.isEmpty()) {
            return new SuggestionsResponse(List.of());
        }
        Map<UUID, User> users = suggestable(viewerId, candidates.keySet());
        String myCity = myCity(viewerId);
        List<Candidate> ranked = candidates.values().stream()
                .filter(candidate -> users.containsKey(candidate.userId))
                .map(candidate -> users.get(candidate.userId).isVerified() ? candidate.boosted(VERIFIED_BOOST) : candidate)
                .map(candidate -> INTEREST.equals(candidate.reason)
                        ? candidate.labelled(withCity(candidate.reasonLabel, myCity, users.get(candidate.userId)))
                        : candidate)
                .sorted(Comparator.comparingDouble((Candidate candidate) -> -candidate.score)
                        .thenComparing(candidate -> -users.get(candidate.userId).getFollowerCount()))
                .limit(size)
                .toList();
        return new SuggestionsResponse(toItems(viewerId, ranked, users));
    }

    @Override
    @Transactional(readOnly = true)
    public OnboardingSuggestionsResponse suggestFollowsForOnboarding(UUID viewerId) {
        List<Interest> picked = interestRepository.findByUser(viewerId);
        List<Integer> interestIds = picked.isEmpty()
                ? discoveryRepository.countInterests(viewerId).stream()
                        .limit(FALLBACK_INTERESTS)
                        .map(DiscoveryRepository.InterestCountRow::getId)
                        .toList()
                : picked.stream().map(Interest::getId).toList();
        Map<Integer, Interest> interests = interestRepository.findAllById(interestIds).stream()
                .collect(Collectors.toMap(Interest::getId, Function.identity()));
        List<CreatorRow> creators = suggestionRepository.findCreatorsByInterest(viewerId, interestIds);
        List<SourceRow> popular = suggestionRepository.findActiveCreators(viewerId, SOURCE_SIZE);

        Set<UUID> allIds = new HashSet<>();
        creators.forEach(row -> allIds.add(row.getUserId()));
        popular.forEach(row -> allIds.add(row.getUserId()));
        Map<UUID, User> users = allIds.isEmpty() ? Map.of() : suggestable(viewerId, allIds);
        String myCity = myCity(viewerId);

        Set<UUID> used = new HashSet<>();
        List<SuggestionGroupResponse> groups = new ArrayList<>();
        for (Integer interestId : interestIds) {
            Interest interest = interests.get(interestId);
            if (interest == null) {
                continue;
            }
            List<Candidate> picks = creators.stream()
                    .filter(row -> row.getInterestId().equals(interestId))
                    .map(CreatorRow::getUserId)
                    .filter(users::containsKey)
                    .filter(used::add)
                    .limit(GROUP_SIZE)
                    .map(id -> new Candidate(id, 0, INTEREST,
                            withCity(INTO + interest.getNameEn(), myCity, users.get(id)), null, 0))
                    .toList();
            if (!picks.isEmpty()) {
                groups.add(new SuggestionGroupResponse(
                        new InterestResponse(interest.getId(), interest.getNameEn(), interest.getNameKm()),
                        interest.getNameEn(), interest.getNameKm(), toItems(viewerId, picks, users)));
            }
        }
        List<Candidate> popularPicks = popular.stream()
                .map(SourceRow::getUserId)
                .filter(id -> users.containsKey(id) && users.get(id).getAccountType() == AccountType.PUBLIC)
                .filter(used::add)
                .limit(POPULAR_GROUP_SIZE)
                .map(id -> new Candidate(id, 0, POPULAR, "Popular on Zolie", null, 0))
                .toList();
        if (!popularPicks.isEmpty()) {
            groups.add(new SuggestionGroupResponse(null, "Popular on Zolie", "ពេញនិយមនៅលើ Zolie",
                    toItems(viewerId, popularPicks, users)));
        }
        return new OnboardingSuggestionsResponse(groups);
    }

    private String myCity(UUID viewerId) {
        return userRepository.findById(viewerId).map(User::getCity).map(String::trim)
                .filter(city -> !city.isEmpty())
                .orElse(null);
    }

    private String withCity(String label, String myCity, User user) {
        String city = user.getCity() == null ? null : user.getCity().trim();
        boolean sameCity = myCity != null && city != null && city.equalsIgnoreCase(myCity);
        return sameCity && user.getAccountType() == AccountType.PUBLIC ? label + CITY_SEPARATOR + city : label;
    }

    private void collect(Map<UUID, Candidate> candidates, List<SourceRow> rows, Function<SourceRow, Candidate> toCandidate) {
        rows.stream().map(toCandidate).forEach(candidate -> candidates.merge(candidate.userId, candidate, Candidate::plus));
    }

    private Map<UUID, User> suggestable(UUID viewerId, Set<UUID> ids) {
        return suggestionRepository.findSuggestable(viewerId, ids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
    }

    private List<SuggestionItemResponse> toItems(UUID viewerId, List<Candidate> candidates, Map<UUID, User> users) {
        Map<UUID, UserSummaryResponse> summaries = userMapper.toSummaries(viewerId, candidates.stream()
                        .map(candidate -> users.get(candidate.userId))
                        .toList())
                .stream()
                .collect(Collectors.toMap(UserSummaryResponse::id, Function.identity()));
        return candidates.stream()
                .map(candidate -> new SuggestionItemResponse(summaries.get(candidate.userId), candidate.reason,
                        candidate.reasonLabel, MUTUAL.equals(candidate.reason) ? candidate.mutualName : null,
                        MUTUAL.equals(candidate.reason) ? candidate.mutualCount : null))
                .toList();
    }

    private String followedBy(String name, long total) {
        return total > 1 ? "Followed by " + name + " + " + (total - 1) : "Followed by " + name;
    }

    private record Candidate(UUID userId, double score, String reason, String reasonLabel, String mutualName,
                             long mutualCount) {

        Candidate labelled(String label) {
            return new Candidate(userId, score, reason, label, mutualName, mutualCount);
        }

        Candidate boosted(double extra) {
            return new Candidate(userId, score + extra, reason, reasonLabel, mutualName, mutualCount);
        }

        Candidate plus(Candidate other) {
            Candidate main = other.score > score ? other : this;
            return new Candidate(userId, score + other.score, main.reason, main.reasonLabel, main.mutualName,
                    main.mutualCount);
        }
    }
}
