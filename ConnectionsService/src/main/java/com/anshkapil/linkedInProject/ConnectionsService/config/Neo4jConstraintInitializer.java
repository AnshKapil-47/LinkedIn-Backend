package com.anshkapil.linkedInProject.ConnectionsService.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class Neo4jConstraintInitializer {

    private final Neo4jClient neo4jClient;

    // Runs during bean creation, so the constraint exists before Kafka listeners start consuming
    @PostConstruct
    void createConstraints(){
        neo4jClient.query("CREATE CONSTRAINT person_user_id_unique IF NOT EXISTS " +
                "FOR (p:Person) REQUIRE p.userId IS UNIQUE").run();
    }
}
