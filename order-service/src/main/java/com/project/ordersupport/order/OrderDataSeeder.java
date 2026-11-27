package com.project.ordersupport.order;

import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Component
public class OrderDataSeeder implements CommandLineRunner {

    private final OrderRepository orderRepository;

    public OrderDataSeeder(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Override
    public void run(String... args) {
        if (orderRepository.count() > 0) return;

        CustomerOrder order1 = new CustomerOrder(
                "ORD-1001", "CUST-01", "DELIVERED",
                new BigDecimal("129.99"), Instant.now().minus(5, ChronoUnit.DAYS));
        order1.addItem(new OrderItem("SKU-HEADPHONES", "Noise-Cancelling Headphones", 1, new BigDecimal("129.99")));

        CustomerOrder order2 = new CustomerOrder(
                "ORD-1002", "CUST-01", "DELIVERED",
                new BigDecimal("24.50"), Instant.now().minus(25, ChronoUnit.DAYS));
        order2.addItem(new OrderItem("SKU-MUG", "Ceramic Travel Mug", 1, new BigDecimal("24.50")));

        CustomerOrder order3 = new CustomerOrder(
                "ORD-2001", "CUST-02", "SHIPPED",
                new BigDecimal("89.00"), null);
        order3.addItem(new OrderItem("SKU-KEYBOARD", "Mechanical Keyboard", 1, new BigDecimal("89.00")));

        orderRepository.save(order1);
        orderRepository.save(order2);
        orderRepository.save(order3);
    }
}