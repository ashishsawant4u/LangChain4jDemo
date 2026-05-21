package com.devex.langchain4jdemo.dtos;

import java.util.Map;

public record SampleDataRecord(
        Map<String,String> metadata,
        String content
) {}