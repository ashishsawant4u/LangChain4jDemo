package com.devex.langchain4jdemo.configurations;

import dev.langchain4j.model.chat.request.ResponseFormat;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.store.embedding.qdrant.QdrantEmbeddingStore;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import io.qdrant.client.grpc.Collections;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import com.devex.langchain4jdemo.services.OllamaAiService;

@Configuration
public class LangChain4jConfigurations {

    @Value("${ollama.base-url:http://localhost:11434}")
    private String ollamaBaseUrl;

    @Value("${ollama.embedding.model:nomic-embed-text}")
    private String ollamaModel;

    // @Value("${vectorstore.mariadb.url}")
    // private String dbUrl;

    // @Value("${vectorstore.mariadb.username}")
    // private String dbUsername;

    // @Value("${vectorstore.mariadb.password}")
    // private String dbPassword;

    // @Value("${vectorstore.mariadb.products.table}")
    // private String productsTable;

    //@Value("${vectorstore.mariadb.dimensions}")
    //private String dimensions;

    @Value("${vectorstore.qdrant.host}")
    private String qdrantHost;

    @Value("${vectorstore.qdrant.port}")
    private String qdrantPort;

    @Value("${vectorstore.qdrant.cloud.host}")
    private String qdrantCloudHost;

    @Value("${vectorstore.qdrant.cloud.port}")
    private String qdrantCloudPort;

    @Value("${vectorstore.qdrant.product.collection.name.for.dense}")
    private String qdrantProductCollection;

    @Value("${vectorstore.qdrant.cloud.api.key}")
    private String qdrantCloudApiKey;

    @Value("${python.rest.client.url}")
    private String pythonRestClientUrl;

    @Bean
    public OllamaEmbeddingModel ollamaEmbeddingModel() {
        return OllamaEmbeddingModel.builder()
                .baseUrl(ollamaBaseUrl)
                .modelName(ollamaModel)
                .build();
    }


    @Bean
    public QdrantEmbeddingStore qdrantEmbeddingStore() {
        return QdrantEmbeddingStore.builder()
                .host(qdrantHost)
                .port(Integer.parseInt(qdrantPort))
                .collectionName(qdrantProductCollection)
                .build();
    }

    @Bean
    public QdrantClient qdrantClient() {
        return new QdrantClient(QdrantGrpcClient.newBuilder(qdrantHost,Integer.parseInt(qdrantPort),false).build());
    }

    @Bean
    public QdrantClient qdrantCloudClient() {

        QdrantGrpcClient cloudClient =  QdrantGrpcClient
                                                    .newBuilder(qdrantCloudHost, Integer.parseInt(qdrantCloudPort),true)
                                                    .withApiKey(qdrantCloudApiKey).build();
        return new QdrantClient(cloudClient);
    }


    //@PostConstruct
    public void qdrantProductCollection() {
       try {
           QdrantClient qdrantClient = new QdrantClient(QdrantGrpcClient.newBuilder(qdrantHost,Integer.parseInt("6333"),false).build());

           if(qdrantClient.listCollectionsAsync().get().stream().noneMatch(c -> c.equals(qdrantProductCollection)))
           {
               qdrantClient.createCollectionAsync(qdrantProductCollection,
                   Collections.VectorParams.newBuilder()
                           .setDistance(Collections.Distance.Cosine)
                           .setSize(1024)
                           .build()
                        ).get();
           }
       }
       catch (Exception e) {
           e.printStackTrace();
       }
    }

    @Bean
    public OllamaChatModel ollamaChatModel() {
        return OllamaChatModel.builder()
                .baseUrl(ollamaBaseUrl)
                .modelName("qwen2.5-coder:14b")
                .temperature(0.0)          // 0.0 = deterministic, important for structured output
                .timeout(Duration.ofMinutes(12))
                .responseFormat(ResponseFormat.JSON)
                .build();
    }

    @Bean
    public OllamaAiService ollamaAiService(
            final OllamaChatModel ollamaChatModel) {

        return AiServices.builder(OllamaAiService.class)
                .chatModel(ollamaChatModel)
                .build();
    }

    @Bean
    public RestClient pythonRestClient() {
        return RestClient.builder()
                .baseUrl(pythonRestClientUrl)
                .build();
    }
}
