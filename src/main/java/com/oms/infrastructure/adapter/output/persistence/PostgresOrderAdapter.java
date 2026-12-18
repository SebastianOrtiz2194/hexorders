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
        OrderJpaEntity entity = mapper.toJpaEntity(order);
        // Hibernate increments the version only when the UPDATE runs. Without the flush that
        // happens at commit, after the returned Order was already built with the old version.
        OrderJpaEntity savedEntity = jpaRepository.saveAndFlush(entity);
        return mapper.toDomainModel(savedEntity);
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
