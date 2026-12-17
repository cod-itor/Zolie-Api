package com.example.zolieapi.service.event;

import com.example.zolieapi.model.Post;

public record PostFeedEvent(String type, Post post) {

    public static final String NEW_POST = "new_post";
    public static final String POST_REMOVED = "post_removed";
}
