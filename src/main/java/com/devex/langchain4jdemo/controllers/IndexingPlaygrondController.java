package com.devex.langchain4jdemo.controllers;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.store.embedding.qdrant.QdrantEmbeddingStore;
import io.qdrant.client.PointIdFactory;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.ValueFactory;
import io.qdrant.client.grpc.Collections;
import io.qdrant.client.grpc.Common;
import io.qdrant.client.grpc.JsonWithInt;
import io.qdrant.client.grpc.Points;
import jakarta.annotation.Resource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import com.devex.langchain4jdemo.dtos.SampleDataRecord;
import com.devex.langchain4jdemo.dtos.SpladeVectorResponse;

@RestController
@RequestMapping("/indexing")
public class IndexingPlaygrondController {

    private static final Logger LOG = LoggerFactory.getLogger(VectorSearchController.class);

    @Resource(name = "ollamaEmbeddingModel")
    private OllamaEmbeddingModel ollamaEmbeddingModel;

    @Resource(name = "qdrantEmbeddingStore")
    private QdrantEmbeddingStore qdrantEmbeddingStore;

    @Value("${vectorstore.qdrant.product.collection.name.for.dense}")
    private String qdrantCollectionForDense;

    @Value("${vectorstore.qdrant.product.collection.name.for.sparse}")
    private String qdrantCollectionForSparse;

    @Value("${vectorstore.qdrant.product.collection.name.for.splade}")
    private String qdrantCollectionForSplade;

    @Resource(name = "qdrantClient")
    private QdrantClient qdrantClient;

    @Resource(name = "qdrantCloudClient")
    private QdrantClient qdrantCloudClient;

    @Resource(name = "pythonRestClient")
    private RestClient pythonRestClient;

    @GetMapping("/qdrant/dense")
    public ResponseEntity<String> qdrantDenseIndexing() throws Exception {

        if(!qdrantClient.collectionExistsAsync(qdrantCollectionForDense).get()) {

            Collections.VectorParams vectorParams = Collections.VectorParams.newBuilder()
                    .setSize(1024)
                    .setDistance(Collections.Distance.Cosine) // Choose Cosine, Dot, or Euclid
                    .setOnDisk(true) // CRITICAL: Tells Qdrant to store vectors on disk to save RAM
                    .build();

            qdrantClient.createCollectionAsync(qdrantCollectionForDense, vectorParams).get();
        }
        else {
            qdrantClient.deleteAsync(qdrantCollectionForDense, Common.Filter.newBuilder().build()).get();
        }



        final List<SampleDataRecord> sampleRecords = getSampleDataRecords();

        DocumentSplitter splitter = DocumentSplitters.recursive(512, 50);
        List<TextSegment> allSegments = new ArrayList<>();

        for (SampleDataRecord data : sampleRecords) {
            // 1. Create a Document from your product data
            String content = data.content();
            Map<String, String> metadata = data.metadata();
            Document doc = Document.from(content, Metadata.from(metadata));

            // 2. Split the document into segments (chunks)
            List<TextSegment> segments = splitter.split(doc);

            // 3. Add all chunks of this product to the main list
            allSegments.addAll(segments);
        }

        // 4. Finally, embed and store
        List<Embedding> embeddings = ollamaEmbeddingModel.embedAll(allSegments).content();
        qdrantEmbeddingStore.addAll(embeddings, allSegments);

        return ResponseEntity.ok().body("done");
    }

    @GetMapping("/qdrant/sparse")
    public ResponseEntity<String> qdrantIndexingForSparse() throws Exception{

        if(!qdrantClient.collectionExistsAsync(qdrantCollectionForSparse).get()) {
            Collections.SparseVectorParams sparseVectorParams = Collections.SparseVectorParams.newBuilder()
                    .setModifier(Collections.Modifier.Idf)
                    .build();

            Map<String, Collections.SparseVectorParams> sparseConfigMap = new HashMap<>();
            sparseConfigMap.put("text_sparse",sparseVectorParams);

            qdrantClient.createCollectionAsync(Collections.CreateCollection.newBuilder()
                    .setCollectionName(qdrantCollectionForSparse)
                    .setSparseVectorsConfig(Collections.SparseVectorConfig.newBuilder().putAllMap(sparseConfigMap).build())
                    .build()).get();
        }
        else {
            qdrantClient.deleteAsync(qdrantCollectionForSparse, Common.Filter.newBuilder().build()).get();
        }



        final List<SampleDataRecord> sampleRecords = getSampleDataRecords();


        sampleRecords.forEach(p -> {
            try {
                Points.PointStruct pointToInsert = getPoint(p);

                qdrantClient.upsertAsync(qdrantCollectionForSparse, List.of(pointToInsert)).get();

            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            } catch (ExecutionException e) {
                throw new RuntimeException(e);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });


        return ResponseEntity.ok().body("done");
    }

    private Points.PointStruct getPoint(SampleDataRecord data) throws Exception {

        final Points.Document doc = Points.Document.newBuilder().setText(data.content()).setModel("Qdrant/bm25").build();

        var vector = Points.Vector.newBuilder().setDocument(doc).build();

        Common.PointId pointId = PointIdFactory.id(UUID.randomUUID());

        Points.NamedVectors namedVectors = Points.NamedVectors.newBuilder().putVectors("text_sparse", vector).build();

        Points.Vectors vectors = Points.Vectors.newBuilder().setVectors(namedVectors).build();

        Map<String, JsonWithInt.Value> payload = Map.of(
                "code", ValueFactory.value(data.metadata().toString()),
                "text_segment", ValueFactory.value(data.content())
        );

        Points.PointStruct point = Points.PointStruct.newBuilder().setId(pointId).setVectors(vectors).putAllPayload(payload).build();

        return point;
    }

    @GetMapping("/qdrant/splade")
    public ResponseEntity<String> qdrantIndexingForSplade() throws Exception{

        if(!qdrantClient.collectionExistsAsync(qdrantCollectionForSplade).get()) {
            Map<String, Collections.SparseVectorParams> sparseConfigMap = new HashMap<>();
            sparseConfigMap.put("text_splade", Collections.SparseVectorParams.newBuilder().build());

            qdrantClient.createCollectionAsync(Collections.CreateCollection.newBuilder()
                    .setCollectionName(qdrantCollectionForSplade)
                    .setSparseVectorsConfig(Collections.SparseVectorConfig.newBuilder().putAllMap(sparseConfigMap).build())
                    .build()).get();
        }
        else {
            qdrantClient.deleteAsync(qdrantCollectionForSplade, Common.Filter.newBuilder().build()).get();
        }


        final List<SampleDataRecord> sampleRecords = getSampleDataRecords();

        sampleRecords.forEach(p -> {
            try {
                Points.PointStruct pointToInsert = getPointForSplade(p);

                qdrantClient.upsertAsync(qdrantCollectionForSplade, List.of(pointToInsert)).get();

            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            } catch (ExecutionException e) {
                throw new RuntimeException(e);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });



        return ResponseEntity.ok().body("done");
    }

    private Points.PointStruct getPointForSplade(SampleDataRecord data) throws Exception {

        SpladeVectorResponse vectorData = pythonRestClient.post()
                .uri("/vectorize") // This appends to the baseUrl cleanly
                .body(Map.of("text", data.content()))
                .retrieve()
                .body(SpladeVectorResponse.class);

        Points.SparseVector sparseVector = Points.SparseVector.newBuilder()
                .addAllIndices(vectorData.indices())
                .addAllValues(vectorData.values())
                .build();

        final Points.Vector vector = Points.Vector.newBuilder().setSparse(sparseVector).build();

        Common.PointId pointId = PointIdFactory.id(UUID.randomUUID());

        Points.NamedVectors namedVectors = Points.NamedVectors.newBuilder().putVectors("text_splade", vector).build();

        Points.Vectors vectors = Points.Vectors.newBuilder().setVectors(namedVectors).build();

        Map<String, JsonWithInt.Value> payload = Map.of(
                "code", ValueFactory.value(data.metadata().toString()),
                "text_segment", ValueFactory.value(data.content())
        );

        Points.PointStruct point = Points.PointStruct.newBuilder().setId(pointId).setVectors(vectors).putAllPayload(payload).build();

        return point;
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
}