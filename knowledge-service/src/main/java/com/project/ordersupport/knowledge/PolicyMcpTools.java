package com.project.ordersupport.knowledge;

import org.springframework.ai.document.Document;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

@Service
public class PolicyMcpTools {

    private final VectorStore vectorStore;

    public PolicyMcpTools(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    @McpTool(
            name = "search_policy",
            description = "Search store return, refund, damaged-item, and shipping policies. Always cite the returned policyId and title."
    )
    public String searchPolicy(
            @McpToolParam(description = "Natural language search query about store policies", required = true)
            String query
    ) {
        List<Document> matches = vectorStore.similaritySearch(
                SearchRequest.builder()
                        .query(query)
                        .topK(3)
                        .similarityThreshold(0.55)
                        .build()
        );

        if (matches.isEmpty()) {
            return "NO_MATCHING_POLICY_FOUND";
        }

        return matches.stream()
                .map(doc -> String.format(
                        "[Policy: %s | Title: %s | Version: %s]%n%s",
                        doc.getMetadata().getOrDefault("policyId", "UNKNOWN"),
                        doc.getMetadata().getOrDefault("title", "Untitled"),
                        doc.getMetadata().getOrDefault("version", "1.0"),
                        doc.getText()
                ))
                .collect(Collectors.joining("\n---\n"));
    }
}