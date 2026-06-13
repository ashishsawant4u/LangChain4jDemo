package com.devex.langchain4jdemo.controllers;

import static io.qdrant.client.ConditionFactory.matchKeyword;
import static io.qdrant.client.ConditionFactory.range;
import static io.qdrant.client.QueryFactory.nearest;
import static java.util.Map.entry;

import io.qdrant.client.PointIdFactory;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.ValueFactory;
import io.qdrant.client.grpc.Collections;
import io.qdrant.client.grpc.Common;
import io.qdrant.client.grpc.JsonWithInt;
import io.qdrant.client.grpc.Points;
import jakarta.annotation.Resource;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import com.devex.langchain4jdemo.dtos.ProductDTO;
import com.devex.langchain4jdemo.dtos.SpladeVectorResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/ecom")
public class EcommerceProductsPlaygroundController {

    Logger LOG = LoggerFactory.getLogger(EcommerceProductsPlaygroundController.class);

    private static final String PRODUCT_SPLADE_VECTOR_NAME = "product_splade_vector";

    @Value("classpath:data/ecom-products2.json")
    private org.springframework.core.io.Resource productsJsonFile;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Resource(name = "qdrantClient")
    private QdrantClient qdrantClient;

    @Value("${vectorstore.qdrant.ecom.product.collection.name.for.splade}")
    private String qdrantCollectionForEcomProductsSplade;

    @Resource(name = "pythonRestClient")
    private RestClient pythonRestClient;


    @GetMapping("/products/index/splade")
    public ResponseEntity<String> ecomProductIndexingForSplade() throws Exception{
        createProductCollection();

        final List<ProductDTO> products = loadProducts();

        products.forEach(p -> {

            try {
                Points.PointStruct pointToInsert = getPointForSplade(p);
                qdrantClient.upsertAsync(qdrantCollectionForEcomProductsSplade, List.of(pointToInsert)).get();
            } catch (Exception e) {
                LOG.error("Failed to upsert splade for ecom product", e);
            }

        });

        return ResponseEntity.ok().body("done");
    }

    public List<ProductDTO> loadProducts() throws Exception {
        try (InputStream inputStream = productsJsonFile.getInputStream()) {
            List<ProductDTO> products = objectMapper.readValue(inputStream, new TypeReference<List<ProductDTO>>() {});
            LOG.info("Loaded {} products", products.size());
            return products;
        }
    }

    public void createProductCollection() {

        try {
            if(!qdrantClient.collectionExistsAsync(qdrantCollectionForEcomProductsSplade).get()) {
                Collections.SparseVectorParams sparseVectorParams = Collections.SparseVectorParams.newBuilder()
                        .setModifier(Collections.Modifier.Idf)
                        .build();

                Map<String, Collections.SparseVectorParams> sparseConfigMap = new HashMap<>();
                sparseConfigMap.put(PRODUCT_SPLADE_VECTOR_NAME,sparseVectorParams);

                qdrantClient.createCollectionAsync(Collections.CreateCollection.newBuilder()
                        .setCollectionName(qdrantCollectionForEcomProductsSplade)
                        .setSparseVectorsConfig(Collections.SparseVectorConfig.newBuilder().putAllMap(sparseConfigMap).build())
                        .build()).get();

                createPayloadIndex("brand",Collections.PayloadSchemaType.Keyword);

            }
            else {
                qdrantClient.deleteAsync(qdrantCollectionForEcomProductsSplade, Common.Filter.newBuilder().build()).get();
            }
        } catch (Exception e) {
            LOG.info("exception occurred while creating collection", e);
        }
    }

    public void createPayloadIndex(String fieldName,Collections.PayloadSchemaType schemaType) {
        try {
            qdrantClient.createPayloadIndexAsync(
                    qdrantCollectionForEcomProductsSplade, // Collection Name
                    fieldName,                              // "brand"
                    schemaType,                              // PayloadSchemaType.KEYWORD
                    null, null, null, null                  // Pass nulls for optional params
            ).get();
        } catch (Exception e) {
            LOG.error("exception occurred while creating payload index", e);
        }
    }


    private Points.PointStruct getPointForSplade(ProductDTO product) {

        try {
            SpladeVectorResponse vectorData = fetchPythonVectors("/vectorize",objectMapper.writeValueAsString(product));

            Points.SparseVector sparseVector = Points.SparseVector.newBuilder()
                    .addAllIndices(vectorData.indices())
                    .addAllValues(vectorData.values())
                    .build();

            final Points.Vector vector = Points.Vector.newBuilder().setSparse(sparseVector).build();

            Common.PointId pointId = PointIdFactory.id(UUID.randomUUID());

            Points.NamedVectors namedVectors = Points.NamedVectors.newBuilder().putVectors(PRODUCT_SPLADE_VECTOR_NAME, vector).build();

            Points.Vectors vectors = Points.Vectors.newBuilder().setVectors(namedVectors).build();

            Map<String, JsonWithInt.Value> payload = Map.ofEntries(
                    entry("code", ValueFactory.value(product.code())),
                    entry("name", ValueFactory.value(product.name())),
                    entry("description", ValueFactory.value(product.description())),
                    entry("catalog", ValueFactory.value(product.catalog())),
                    entry("catalogVersion", ValueFactory.value(product.catalogVersion())),
                    entry("approvalStatus", ValueFactory.value(product.approvalStatus())),
                    entry("categories", ValueFactory.value(product.categories())),
                    entry("price", ValueFactory.value(product.price())),
                    entry("brand", ValueFactory.value(product.brand())),
                    entry("color", ValueFactory.value(product.color())),
                    entry("stockStatus", ValueFactory.value(product.stockStatus())),
                    entry("serialNumber", ValueFactory.value(product.serialNumber())),
                    entry("size", ValueFactory.value(product.size())),
                    entry("unit", ValueFactory.value(product.unit()))
            );

            Points.PointStruct point = Points.PointStruct.newBuilder().setId(pointId).setVectors(vectors).putAllPayload(payload).build();

            return point;
        } catch (JsonProcessingException e) {
            LOG.error("exception occurred while creating point", e);
            return null;
        }
    }

    @GetMapping("/products/search/splade")
    public ResponseEntity<List<Map<String, Object>>> searchSplade(@RequestParam String query) {
        try {
            SpladeVectorResponse spladeQueryVector = fetchPythonVectors("/vectorize", query);

            final Common.Filter filter = Common.Filter.newBuilder()
                    //.addMust(matchKeyword("brand", "SpeedStride"))
                   // .addMust(matchKeyword("code", query))
                    .addMust(matchKeyword("catalogVersion", "online"))
                    .addMust(range("price", Common.Range.newBuilder().setGte(10.0).setLte(5000.0).build()))
                    .build();

            final Points.Query pointQuery = nearest(spladeQueryVector.values(), spladeQueryVector.indices());

            Points.QueryPoints queryRequest = Points.QueryPoints.newBuilder()
                    .setCollectionName(qdrantCollectionForEcomProductsSplade)
                    .setQuery(pointQuery)
                    .setUsing(PRODUCT_SPLADE_VECTOR_NAME)
                    .setFilter(filter)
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
            map.put("id", point.getId().getUuid());
            map.put("score", point.getScore());
            point.getPayloadMap().forEach((k, v) ->{
                if(k.equals("price")) {
                    map.put(k,v.getDoubleValue());
                } else {
                    map.put(k,v.getStringValue());
                }

            });
            out.add(map);
        }
        return out;
    }
}
