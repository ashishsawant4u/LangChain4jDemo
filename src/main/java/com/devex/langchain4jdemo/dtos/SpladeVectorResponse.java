package com.devex.langchain4jdemo.dtos;

import java.util.List;

public record SpladeVectorResponse(
        List<Integer> indices,
        List<Float> values
) {}
