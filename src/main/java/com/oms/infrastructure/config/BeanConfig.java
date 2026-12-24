package com.oms.infrastructure.config;

import com.oms.application.port.input.CreateOrderUseCase;
import com.oms.application.port.input.GetOrderUseCase;
import com.oms.application.port.input.UpdateOrderStatusUseCase;
import com.oms.application.port.output.OrderCachePort;
import com.oms.application.port.output.OrderEventPublisherPort;
import com.oms.application.port.output.OrderRepositoryPort;
import com.oms.application.service.CreateOrderService;
import com.oms.application.service.GetOrderService;
import com.oms.application.service.UpdateOrderStatusService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.support.TransactionOperations;

@Configuration
@EnableScheduling
public class BeanConfig {

    @Bean
    public CreateOrderUseCase createOrderUseCase(
            OrderRepositoryPort orderRepositoryPort,
            OrderEventPublisherPort orderEventPublisherPort,
            TransactionOperations transaction) {
        CreateOrderUseCase service = new CreateOrderService(orderRepositoryPort, orderEventPublisherPort);
        // The order and its event are stored together or not at all.
        return command -> transaction.execute(status -> service.createOrder(command));
    }

    @Bean
    public GetOrderUseCase getOrderUseCase(
            OrderRepositoryPort orderRepositoryPort,
            OrderCachePort orderCachePort) {
        return new GetOrderService(orderRepositoryPort, orderCachePort);
    }

    @Bean
    public UpdateOrderStatusUseCase updateOrderStatusUseCase(
            OrderRepositoryPort orderRepositoryPort,
            OrderCachePort orderCachePort) {
        return new UpdateOrderStatusService(orderRepositoryPort, orderCachePort);
    }
}
