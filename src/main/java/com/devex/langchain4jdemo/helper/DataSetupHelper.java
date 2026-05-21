package com.devex.langchain4jdemo.helper;

import jakarta.annotation.Resource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.instancio.Instancio;

import com.devex.langchain4jdemo.dtos.ProductDTO;
import com.devex.langchain4jdemo.services.OllamaAiService;

public class DataSetupHelper {


    public static List<ProductDTO> createSampleProducts() {

        List<ProductDTO> products = new ArrayList<>();

        for(int i=0;i<100;i++) {
            var product = Instancio.create(ProductDTO.class);
            products.add(product);
        }

        return products;
    }

    public static Map<String, Object> buildProductMetadata(final ProductDTO product) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("productCode", Objects.toString(product.code(), ""));
        metadata.put("productName", Objects.toString(product.name(), ""));
        return metadata;
    }

    public static String buildProductContent(final ProductDTO product) {
        StringBuilder content = new StringBuilder();

        appendIfNotEmpty(content, "code", product.code());
        appendIfNotEmpty(content, "name", product.name());
        appendIfNotEmpty(content, "catalog", product.catalog());
        appendIfNotEmpty(content, "catalogVersion", product.catalogVersion());
        appendIfNotEmpty(content, "approvalStatus", product.approvalStatus());
        appendIfNotEmpty(content, "categories", product.categories());

        return content.toString();
    }

    public static void appendIfNotEmpty(final StringBuilder sb,final String label, final String value) {
        if (value != null && !value.isBlank()) {
            sb.append(label).append(": ").append(value).append('\n');
        }
    }

    public static ProductDTO parseResponse(final String response) {
        String[] lines = response.split("\\\n");
        String code = lines[0].trim().split(":")[1].trim();
        String name = lines[1].trim().split(":")[1].trim();
        String catalog = lines[2].split(":")[1].trim();
        String catalogVersion = lines[3].split(":")[1].trim();
        String approvalStatus = lines[4].split(":")[1].trim();
        String categories = lines[5].split(":")[1].trim();

        return new ProductDTO(code,name,catalog,catalogVersion,approvalStatus,categories);
    }

}
