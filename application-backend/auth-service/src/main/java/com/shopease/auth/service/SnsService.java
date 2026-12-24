package com.shopease.auth.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.PublishRequest;
import software.amazon.awssdk.services.sns.model.PublishResponse;

import java.time.Duration;
import java.util.Map;

@Service
public class SnsService {

    private static final Logger log = LoggerFactory.getLogger(SnsService.class);

    private final SnsClient snsClient;
    private final String topicArn;
    private final ObjectMapper objectMapper;

    public SnsService(@Value("${aws.region}") String region,
                      @Value("${aws.sns.topic-arn}") String topicArn,
                      ObjectMapper objectMapper) {
        this.topicArn = topicArn;
        this.objectMapper = objectMapper;
        this.snsClient = SnsClient.builder()
                .region(Region.of(region))
                .credentialsProvider(DefaultCredentialsProvider.create())
                // Signup waits for this call, so don't let a slow SNS hold it up.
                .overrideConfiguration(o -> o.apiCallTimeout(Duration.ofSeconds(5)))
                .build();
    }

    public void publishSignupEvent(String name, String email) {
        PublishRequest request = PublishRequest.builder()
                .topicArn(topicArn)
                .message(toJson(name, email))
                .subject("New User Signup")
                .build();

        PublishResponse response = snsClient.publish(request);
        log.info("Signup event published. messageId={}", response.messageId());
    }

    private String toJson(String name, String email) {
        try {
            return objectMapper.writeValueAsString(Map.of("name", name, "email", email));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize signup event", e);
        }
    }
}
