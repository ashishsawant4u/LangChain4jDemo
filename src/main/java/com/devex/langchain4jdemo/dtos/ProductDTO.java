package com.devex.langchain4jdemo.dtos;

public record ProductDTO(
        String code,
        String name,
        String description,
        String catalog,
        String catalogVersion,
        String approvalStatus,
        String categories,
        double price,
        String stockStatus,
        String serialNumber,
        String brand,
        String size,
        String color,
        String unit
) {}
