package com.project.ordersupport.order;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Map;

@Component
public class OrderMcpTools {

    private final OrderRepository orderRepository;

    public OrderMcpTools(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @McpTool(name = "get_order_details", description = "Fetch details of a specific order after verifying customer ownership.")
    public Object getOrderDetails(
            @McpToolParam(description = "Order ID, e.g., ORD-1001") String orderId,
            @McpToolParam(description = "Authenticated Customer ID, e.g., CUST-01") String customerId) {
        return orderRepository.findByOrderIdAndCustomerId(orderId, customerId)
                .<Object>map(order -> order)
                .orElse(Map.of(
                        "error", "ORDER_NOT_FOUND_OR_UNAUTHORIZED",
                        "message", "No order found for orderId=" + orderId + " belonging to customerId=" + customerId
                ));
    }

    @McpTool(name = "list_customer_orders", description = "List all orders belonging to the authenticated customer.")
    public List<CustomerOrder> listCustomerOrders(
            @McpToolParam(description = "Authenticated Customer ID, e.g., CUST-01") String customerId) {
        return orderRepository.findByCustomerId(customerId);
    }
}