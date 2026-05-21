package com.devex.langchain4jdemo.controllers;

import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.store.embedding.qdrant.QdrantEmbeddingStore;
import io.qdrant.client.ConditionFactory;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.grpc.Common;
import io.qdrant.client.grpc.Points;
import jakarta.annotation.Resource;

import java.util.List;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.devex.langchain4jdemo.helper.DataSetupHelper;
import com.devex.langchain4jdemo.services.OllamaAiService;

@RestController
@RequestMapping("/vector")
public class VectorSearchController {

    private static final Logger LOG = LoggerFactory.getLogger(VectorSearchController.class);

    @Resource(name = "ollamaEmbeddingModel")
    private OllamaEmbeddingModel ollamaEmbeddingModel;

    // @Value("${vectorstore.mariadb.max.results}")
    // private String maxResults;

    // @Value("${vectorstore.mariadb.min.score}")
    // private String minScore;

    @Resource(name = "ollamaAiService")
    private OllamaAiService ollamaAiService;

    @Resource(name = "qdrantEmbeddingStore")
    private QdrantEmbeddingStore  qdrantEmbeddingStore;

    @Resource(name = "qdrantClient")
    private QdrantClient qdrantClient;

    @Value("${vectorstore.qdrant.product.collection.name.for.dense}")
    private String qdrantProductCollection;


    @GetMapping("/qdrant/index")
    public String indexProductsUsingQdrant() {



        List<TextSegment> segments = ollamaAiService.generateProductData().products().stream()
                .map(p -> TextSegment.from(DataSetupHelper.buildProductContent(p),Metadata.from(DataSetupHelper.buildProductMetadata(p)))).collect(Collectors.toList());

        List<Embedding> embeddings = ollamaEmbeddingModel.embedAll(segments).content();

        qdrantEmbeddingStore.addAll(embeddings, segments);

        return  "Indexing OK";
    }

    @GetMapping("/qdrant/search")
    public String searchProductsUsingQdrant(@RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "pageSize", required = false) Integer pageSize,
            @RequestParam(name = "pageNumber", required = false) Integer pageNumber) {

        LOG.info("Search Query : {} ", query);


        StringBuilder searchResults = new StringBuilder();
        searchResults.append("[");

        List<Float> queryVector = ollamaEmbeddingModel.embed(query).content().vectorAsList();

        try {
            Common.Filter sharedFilter = Common.Filter.newBuilder()
                    .addMust(ConditionFactory.matchTextAny("name", query))
                    .build();

            long totalResults = qdrantClient.countAsync(qdrantProductCollection,sharedFilter,false).get();

            LOG.info("Total results: {}", totalResults);

        } catch (Exception e) {
           LOG.error("Error while fetching count", e);
        }

        int offset = pageNumber * pageSize;

        Points.SearchPoints searchRequest = Points.SearchPoints.newBuilder()
                .setCollectionName(qdrantProductCollection)
                .addAllVector(queryVector) // The vector from Ollama
                .setWithPayload(io.qdrant.client.grpc.Points.WithPayloadSelector.newBuilder().setEnable(true).build())
                //.setScoreThreshold(0.3f) // Only show results with > 80% similarity
                .setLimit(pageSize)   // How many items per page
                .setOffset(offset)    // How many items to skip
                .build();

        try {
            List<Points.ScoredPoint> results = qdrantClient.searchAsync(searchRequest).get();

            //LOG.info("Results : {}", results);

            LOG.info("--- Page " + pageNumber + " ---");
            for (int i = 0; i < results.size(); i++) {
                Points.ScoredPoint point  = results.get(i);
                String text = point.getPayloadMap().get("text_segment").getStringValue();
                LOG.info("Result: {} Score {}" , text, point.getScore());
                searchResults.append(text);
                if (i < results.size() - 1) {
                    searchResults.append(",");
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }

        searchResults.append("]");

        return searchResults.toString();
    }

}


