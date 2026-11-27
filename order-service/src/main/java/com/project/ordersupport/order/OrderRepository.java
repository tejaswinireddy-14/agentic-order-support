package com.project.ordersupport.order;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<CustomerOrder, String> {
    Optional<CustomerOrder> findByOrderIdAndCustomerId(String orderId, String customerId);
    List<CustomerOrder> findByCustomerId(String customerId);
}