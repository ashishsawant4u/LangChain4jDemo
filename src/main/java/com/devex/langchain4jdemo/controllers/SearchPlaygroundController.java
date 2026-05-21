package com.devex.langchain4jdemo.controllers;

import static io.qdrant.client.QueryFactory.nearest;

import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.grpc.Points;
import jakarta.annotation.Resource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import com.devex.langchain4jdemo.dtos.SpladeVectorResponse;

@RestController
@RequestMapping("/search")
public class SearchPlaygroundController {

    @Resource(name = "qdrantClient")
    private QdrantClient qdrantClient;

    @Resource(name = "pythonRestClient")
    private RestClient pythonRestClient;

    @Resource(name = "ollamaEmbeddingModel")
    private OllamaEmbeddingModel ollamaEmbeddingModel;

    @Value("${vectorstore.qdrant.product.collection.name.for.dense}")
    private String qdrantCollectionForDense;

    @Value("${vectorstore.qdrant.product.collection.name.for.sparse}")
    private String qdrantCollectionForSparse;

    @Value("${vectorstore.qdrant.product.collection.name.for.splade}")
    private String qdrantCollectionForSplade;


    @GetMapping("/dense")
    public ResponseEntity<List<Map<String, Object>>> searchDense(@RequestParam String query) {
        try {
            List<Float> queryEmbedding = ollamaEmbeddingModel.embed(query).content().vectorAsList();

            Points.QueryPoints denseRequest = Points.QueryPoints.newBuilder()
                    .setCollectionName(qdrantCollectionForDense)
                    .setQuery(nearest(queryEmbedding))
                    .setLimit(5)
                    .setWithPayload(Points.WithPayloadSelector.newBuilder().setEnable(true).build())
                    .build();

            List<Points.ScoredPoint> results = qdrantClient.queryAsync(denseRequest).get();

            return ResponseEntity.ok(formatResponse(results));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @GetMapping("/sparse")
    public ResponseEntity<List<Map<String, Object>>> searchSparse(@RequestParam String query) {
        try {

            Points.Document doc = Points.Document.newBuilder()
                    .setText(query)
                    .setModel("Qdrant/bm25")
                    .build();

            Points.Query queryTarget = nearest(doc);

            Points.QueryPoints queryRequest = Points.QueryPoints.newBuilder()
                    .setCollectionName(qdrantCollectionForSparse)
                    .setQuery(queryTarget)
                    .setUsing("text_sparse")
                    .setLimit(5)
                    .setWithPayload(Points.WithPayloadSelector.newBuilder().setEnable(true).build())
                    .build();

            // 🟢 Change the type to List<Points.ScoredPoint>
            List<Points.ScoredPoint> results = qdrantClient.queryAsync(queryRequest).get();
            return ResponseEntity.ok(formatResponse(results));

        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @GetMapping("/splade")
    public ResponseEntity<List<Map<String, Object>>> searchSplade(@RequestParam String query) {
        try {
            SpladeVectorResponse spladeQueryVector = fetchPythonVectors("/vectorize", query);

            Points.QueryPoints queryRequest = Points.QueryPoints.newBuilder()
                    .setCollectionName(qdrantCollectionForSplade)
                    .setQuery(nearest(spladeQueryVector.values(), spladeQueryVector.indices()))
                    .setUsing("text_splade")
                    .setLimit(5)
                    .setWithPayload(Points.WithPayloadSelector.newBuilder().setEnable(true).build())
                    .build();

            List<Points.ScoredPoint> results = qdrantClient.queryAsync(queryRequest).get();
            return ResponseEntity.ok(formatResponse(results));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    private SpladeVectorResponse fetchPythonVectors(String endpoint, String text) {
        return pythonRestClient.post()
                .uri(endpoint)
                .body(Map.of("text", text))
                .retrieve()
                .body(SpladeVectorResponse.class);
    }

    private List<Map<String, Object>> formatResponse(List<Points.ScoredPoint> rawPoints) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Points.ScoredPoint point : rawPoints) {
            Map<String, Object> map = new HashMap<>();
            map.put("id", point.getId().getNum());
            map.put("score", point.getScore());
            if (point.getPayloadMap().containsKey("text_segment")) {
                map.put("content", point.getPayloadMap().get("text_segment").getStringValue());
            }
            out.add(map);
        }
        return out;
    }



}
