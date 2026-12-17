package com.example.zolieapi.service.event;

import com.example.zolieapi.model.Story;

public record StoryFeedEvent(String type, Story story) {

    public static final String NEW_STORY = "new_story";
    public static final String STORY_REMOVED = "story_removed";
}
