package com.project.ordersupport.orchestrator;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ChatTurnLogRepository extends JpaRepository<ChatTurnLog, Long> {
    List<ChatTurnLog> findTop6BySessionIdOrderByCreatedAtDesc(String sessionId);
    List<ChatTurnLog> findBySessionIdOrderByCreatedAtAsc(String sessionId);
}