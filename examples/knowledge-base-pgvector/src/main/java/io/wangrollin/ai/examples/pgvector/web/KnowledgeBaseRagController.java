package io.wangrollin.ai.examples.pgvector.web;

import io.wangrollin.ai.examples.pgvector.model.RagAnswer;
import io.wangrollin.ai.examples.pgvector.workflow.KnowledgeBaseRagService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Thin HTTP boundary around the durable RAG workflow. */
@RestController
@RequestMapping("/knowledge")
public class KnowledgeBaseRagController {
    private final KnowledgeBaseRagService service;

    public KnowledgeBaseRagController(KnowledgeBaseRagService service) {
        this.service = service;
    }

    @GetMapping("/answer")
    public RagAnswer answer(@RequestParam String question) {
        return service.answer(question);
    }
}
