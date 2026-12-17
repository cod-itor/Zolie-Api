package com.example.zolieapi.common;

import java.util.Set;
import lombok.experimental.UtilityClass;

@UtilityClass
public class OffensiveWords {

    public static final Set<String> WORDS = Set.of(
            "fuck", "fucking", "fucker", "fuckers", "motherfucker", "fck", "stfu",
            "shit", "bullshit", "bitch", "bitches", "bastard", "asshole", "dumbass", "jackass",
            "cunt", "twat", "wanker", "slut", "whore", "retard", "retarded",
            "faggot", "fag", "nigger", "nigga", "kys", "kill yourself", "go die", "piss off");
}
