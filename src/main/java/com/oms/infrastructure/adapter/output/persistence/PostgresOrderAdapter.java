package com.oms.infrastructure.adapter.output.persistence;

import com.oms.application.port.output.OrderRepositoryPort;
import com.oms.domain.model.Order;
import com.oms.domain.model.OrderStatus;
import com.oms.domain.model.PagedResult;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class PostgresOrderAdapter implements OrderRepositoryPort {

    private final JpaOrderRepository jpaRepository;
    private final OrderPersistenceMapper mapper;

    @Override
    @Transactional
    public Order save(Order order) {
        return mapper.toDomainModel(jpaRepository.save(mapper.toJpaEntity(order)));
    }

    @Override
    @Transactional
    public Order updateStatus(Order order) {
        int updated = jpaRepository.updateStatus(
                order.getId(), order.getVersion(), order.getStatus().name(), order.getUpdatedAt());
        if (updated == 0) {
            throw new ObjectOptimisticLockingFailureException(OrderJpaEntity.class, order.getId());
        }
        return order.toBuilder().version(order.getVersion() + 1).build();
    }

    @Override
    public Optional<Order> findById(UUID id) {
        return jpaRepository.findById(id).map(mapper::toDomainModel);
    }

    @Override
    public PagedResult<Order> findAll(int page, int size) {
        return toPagedResult(jpaRepository.findAll(newestFirst(page, size)));
    }

    @Override
    public PagedResult<Order> findByStatus(int page, int size, OrderStatus status) {
        return toPagedResult(jpaRepository.findByStatus(status.name(), newestFirst(page, size)));
    }

    private static Pageable newestFirst(int page, int size) {
        return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
    }

    private PagedResult<Order> toPagedResult(Page<OrderJpaEntity> entityPage) {
        return new PagedResult<>(
                mapper.toDomainList(entityPage.getContent()),
                entityPage.getNumber(),
                entityPage.getSize(),
                entityPage.getTotalElements(),
                entityPage.getTotalPages()
        );
    }
}
