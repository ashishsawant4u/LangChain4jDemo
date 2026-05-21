package com.devex.langchain4jdemo.services;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

import java.util.List;

import com.devex.langchain4jdemo.dtos.ProductDTO;
import com.devex.langchain4jdemo.dtos.ProductResponseDTO;

public interface OllamaAiService {

    @SystemMessage("""
            You are a product search assistant for an e-commerce platform.
            Extract and structure product information from the provided context.
            Always respond with accurate data from the context only.
            """)
    @UserMessage("""
            Based on the following product search results, structure the response:

            Query: {{query}}

            Search Results Context:
            {{context}}

            Return the top products that best match the query.
            """)
      ProductResponseDTO structuredResponse(@V("query") String query, @V("context") String responseContext);



    @UserMessage("Generate a list of exactly 20 unique and realistic products.")
      ProductResponseDTO generateProductData();
}
