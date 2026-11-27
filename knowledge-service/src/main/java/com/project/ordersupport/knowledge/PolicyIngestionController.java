
package com.project.ordersupport.knowledge;

import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/policies")
public class PolicyIngestionController {

    private final VectorStore vectorStore;

    private final TokenTextSplitter textSplitter = TokenTextSplitter.builder()
            .withChunkSize(300)
            .withMinChunkSizeChars(100)
            .withMinChunkLengthToEmbed(5)
            .withMaxNumChunks(10000)
            .withKeepSeparator(true)
            .build();

    public PolicyIngestionController(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    public record PolicyUploadRequest(
            String policyId,
            String title,
            String version,
            String content
    ) {
    }

    @PostMapping("/ingest")
    public ResponseEntity<Map<String, Object>> ingestPolicy(
            @RequestBody PolicyUploadRequest req) {

        Document baseDoc = new Document(
                req.content(),
                Map.of(
                        "policyId", req.policyId(),
                        "title", req.title(),
                        "version", req.version()
                )
        );

        List<Document> chunks = textSplitter.apply(List.of(baseDoc));

        vectorStore.add(chunks);

        return ResponseEntity.ok(
                Map.of(
                        "status", "INGESTED",
                        "policyId", req.policyId(),
                        "chunksStored", chunks.size()
                )
        );
    }
}
