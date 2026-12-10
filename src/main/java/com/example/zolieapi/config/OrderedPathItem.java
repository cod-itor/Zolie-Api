package com.example.zolieapi.config;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import io.swagger.v3.oas.models.PathItem;

@JsonPropertyOrder({"summary", "description", "get", "post", "put", "patch", "delete"})
public class OrderedPathItem extends PathItem {

    public static OrderedPathItem copyOf(PathItem source) {
        OrderedPathItem copy = new OrderedPathItem();
        copy.setSummary(source.getSummary());
        copy.setDescription(source.getDescription());
        copy.setGet(source.getGet());
        copy.setPost(source.getPost());
        copy.setPut(source.getPut());
        copy.setPatch(source.getPatch());
        copy.setDelete(source.getDelete());
        copy.setOptions(source.getOptions());
        copy.setHead(source.getHead());
        copy.setTrace(source.getTrace());
        copy.setServers(source.getServers());
        copy.setParameters(source.getParameters());
        copy.set$ref(source.get$ref());
        copy.setExtensions(source.getExtensions());
        return copy;
    }
}
