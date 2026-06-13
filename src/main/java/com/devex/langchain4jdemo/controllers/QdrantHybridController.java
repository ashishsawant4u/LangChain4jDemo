package com.devex.langchain4jdemo.controllers;

import static io.qdrant.client.PointIdFactory.id;
import static io.qdrant.client.QueryFactory.nearest;
import static io.qdrant.client.ValueFactory.value;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.store.embedding.qdrant.QdrantEmbeddingStore;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.VectorsFactory;
import io.qdrant.client.grpc.Collections;
import io.qdrant.client.grpc.Points;
import jakarta.annotation.Resource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import com.devex.langchain4jdemo.dtos.SampleDataRecord;

@RestController
@RequestMapping("/hybrid")
public class QdrantHybridController {

    @Resource(name = "qdrantClient")
    private QdrantClient qdrantClient;

    @Resource(name = "pythonRestClient")
    private RestClient pythonRestClient;

    @Resource(name = "ollamaEmbeddingModel")
    private OllamaEmbeddingModel ollamaEmbeddingModel;

    @Resource(name = "qdrantEmbeddingStore")
    private QdrantEmbeddingStore qdrantEmbeddingStore;

    @Value("${vectorstore.qdrant.product.collection.name.for.hybrid}")
    private String qdrantCollectionForHybrid;



    @GetMapping("/index")
    public ResponseEntity<String> hybridIndexing() throws Exception {

        //dense collection
        Collections.VectorParams denseVectorParams = Collections.VectorParams.newBuilder()
                .setSize(1024)
                .setDistance(Collections.Distance.Cosine) // Choose Cosine, Dot, or Euclid
                .setOnDisk(true) // CRITICAL: Tells Qdrant to store vectors on disk to save RAM
                .build();

        Map<String, Collections.VectorParams> denseConfigMap = new HashMap<>();
        denseConfigMap.put("text_dense", denseVectorParams);

        Collections.VectorParamsMap denseParamMap = Collections.VectorParamsMap.newBuilder().putAllMap(denseConfigMap).build();

        //sparse collection
        Collections.SparseVectorParams sparseVectorParams = Collections.SparseVectorParams.newBuilder()
                .setModifier(Collections.Modifier.Idf)
                .setIndex(Collections.SparseIndexConfig.newBuilder().setOnDisk(true).build()) // CRITICAL: Tells Qdrant to store vectors on disk to save RAM
                .build();

        Map<String, Collections.SparseVectorParams> sparseConfigMap = new HashMap<>();
        sparseConfigMap.put("text_sparse",sparseVectorParams);



        qdrantClient.createCollectionAsync(Collections.CreateCollection.newBuilder()
                .setCollectionName(qdrantCollectionForHybrid)
                 .setVectorsConfig(Collections.VectorsConfig.newBuilder().setParamsMap(denseParamMap).build())
                .setSparseVectorsConfig(Collections.SparseVectorConfig.newBuilder().putAllMap(sparseConfigMap).build())
                .build()).get();

        final List<SampleDataRecord> sampleRecords = getSampleDataRecords();

        for (SampleDataRecord data : sampleRecords) {

            //dense
            final TextSegment segment = TextSegment.from(data.content());
            var embedding = ollamaEmbeddingModel.embed(segment);
            var denseVectorEmbedding = VectorsFactory.vectors(embedding.content().vectorAsList()).getVector();

            //sparse
            Points.Document doc = Points.Document.newBuilder().setText(data.content()).setModel("Qdrant/bm25").build();
            var sparseVectorEmbedding = Points.Vector.newBuilder().setDocument(doc).build();

            Points.NamedVectors namedVectors = Points.NamedVectors.newBuilder()
                    .putVectors("text_dense",denseVectorEmbedding)
                    .putVectors("text_sparse", sparseVectorEmbedding)
                    .build();

            final Points.Vectors combinedVector = Points.Vectors.newBuilder().setVectors(namedVectors).build();

            try {
                Points.PointStruct point = Points.PointStruct.newBuilder()
                        .setId(id(UUID.randomUUID()))
                        .setVectors(combinedVector)
                        .putAllPayload(Map.of(
                                "metadata", value(data.metadata().toString()),
                                "text_segment", value(data.content())
                        ))
                        .build();

                qdrantClient.upsertAsync(qdrantCollectionForHybrid, List.of(point)).get();
            }
            catch (Exception e) {

            }


        }

        return ResponseEntity.ok().body("done");
    }

    @GetMapping("/search")
    public ResponseEntity<List<Map<String, Object>>> hybridSearch(@RequestParam String query) throws Exception {

        List<Float> queryEmbedding = ollamaEmbeddingModel.embed(query).content().vectorAsList();

        Points.PrefetchQuery densePrefetch = Points.PrefetchQuery.newBuilder()
                .setQuery(nearest(queryEmbedding))
                .setUsing("text_dense")
                .setLimit(5)
                .build();


        Points.Document doc = Points.Document.newBuilder().setText(query).setModel("Qdrant/bm25").build();

        Points.Query queryTarget = nearest(doc);

        Points.PrefetchQuery sparsePrefetch = Points.PrefetchQuery.newBuilder()
                .setQuery(queryTarget)
                .setUsing("text_sparse")
                .setLimit(5)
                .build();

        final Points.Query fusion = Points.Query.newBuilder().setFusion(Points.Fusion.RRF).build();
        Points.QueryPoints queryRequest = Points.QueryPoints.newBuilder()
                .setCollectionName(qdrantCollectionForHybrid)
                .addPrefetch(densePrefetch)   // First Prefetch Retriever
                .addPrefetch(sparsePrefetch)  // Second Prefetch Retriever
                .setQuery(fusion)
                .setLimit(5) // Final hybrid payload output limit
                .setWithPayload(Points.WithPayloadSelector.newBuilder().setEnable(true).build())
                .build();

        List<Points.ScoredPoint> results = qdrantClient.queryAsync(queryRequest).get();
        return ResponseEntity.ok(formatResponse(results));

    }

    private static List<SampleDataRecord> getSampleDataRecords() {

        List<SampleDataRecord> sampleRecords = List.of(
                new SampleDataRecord(Map.of("category","Electronics","tags","audio, portable"), "A portable music device."),
                new SampleDataRecord(Map.of("category","Electronics","tags","audio, mp3"), "Compact audio gear that plays MP3 formats."),
                new SampleDataRecord(Map.of("category","Technology","tags","cellular, mobile"), "Smartphones and cellular technology developments."),
                new SampleDataRecord(Map.of("category","Lifestyle","tags","cooking, food"), "Cooking recipes for baking sourdough bread."),
                new SampleDataRecord(Map.of("category","Finance","tags","investment, stocks"), "Financial investment advice for stock portfolios."),
                new SampleDataRecord(Map.of("category","Finance","tags","investment, stocks"), "Large cap companies for stock portfolios.")
        );
        return sampleRecords;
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
