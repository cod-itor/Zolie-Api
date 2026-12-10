package com.example.zolieapi.controller;

import com.example.zolieapi.dto.request.AddMembersRequest;
import com.example.zolieapi.dto.request.CreateGroupRequest;
import com.example.zolieapi.dto.request.MemberRoleRequest;
import com.example.zolieapi.dto.request.UpdateGroupRequest;
import com.example.zolieapi.dto.response.ConversationResponse;
import com.example.zolieapi.dto.response.GroupMemberResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.GroupChatService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/conversations")
@RequiredArgsConstructor
public class GroupChatController {

    private final GroupChatService groupChatService;
    private final CurrentUser currentUser;

    @PostMapping("/groups")
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationResponse create(@Valid @RequestBody CreateGroupRequest request) {
        return groupChatService.create(currentUser.id(), request);
    }

    @PatchMapping("/{id}")
    public ConversationResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateGroupRequest request) {
        return groupChatService.update(currentUser.id(), id, request);
    }

    @GetMapping("/{id}/members")
    public List<GroupMemberResponse> listMembers(@PathVariable UUID id) {
        return groupChatService.listMembers(currentUser.id(), id);
    }

    @PostMapping("/{id}/members")
    public List<GroupMemberResponse> addMembers(@PathVariable UUID id, @Valid @RequestBody AddMembersRequest request) {
        return groupChatService.addMembers(currentUser.id(), id, request.userIds());
    }

    @DeleteMapping("/{id}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeMember(@PathVariable UUID id, @PathVariable UUID userId) {
        groupChatService.removeMember(currentUser.id(), id, userId);
    }

    @PutMapping("/{id}/members/{userId}/role")
    public List<GroupMemberResponse> changeRole(@PathVariable UUID id, @PathVariable UUID userId,
                                                @Valid @RequestBody MemberRoleRequest request) {
        return groupChatService.changeRole(currentUser.id(), id, userId, request.role());
    }

    @PostMapping("/{id}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@PathVariable UUID id) {
        groupChatService.leave(currentUser.id(), id);
    }
}
