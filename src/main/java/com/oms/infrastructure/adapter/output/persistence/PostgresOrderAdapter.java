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

/**
 * Infrastructure Adapter for PostgreSQL persistence.
 * This `@Component` implements the 'OrderRepositoryPort' defined by the Domain layer, 
 * bridging the business requirements with technical relational storage.
 */
@Component
@RequiredArgsConstructor
public class PostgresOrderAdapter implements OrderRepositoryPort {

    private final JpaOrderRepository jpaRepository;
    private final OrderPersistenceMapper mapper;

    /**
     * Persists an Order into the relational database.
     *
     * @param order The rich domain model to save.
     * @return The persisted Order as a domain model, with its new version.
     * @throws org.springframework.dao.OptimisticLockingFailureException if the order was changed
     *         in the database after this instance was loaded.
     */
    @Override
    @Transactional
    public Order save(Order order) {
        // 1. Translate pure business model -> database entity layer (with automatic relationship mapping).
        OrderJpaEntity entity = mapper.toJpaEntity(order);
        
        // 2. Flush now: Hibernate only increments the version when it runs the UPDATE, and without
        //    a flush that happens at commit, after the returned Order was already built.
        OrderJpaEntity savedEntity = jpaRepository.saveAndFlush(entity);
        
        // 3. Translate the Data Access Object (DAO) back into an enriched Domain Entity.
        return mapper.toDomainModel(savedEntity);
    }

    /**
     * Retrieves an order by its unique identifier.
     *
     * @param id Unique identifier of the order.
     * @return An Optional containing the Order domain model if found.
     */
    @Override
    public Optional<Order> findById(UUID id) {
        // Direct fetcher utilizing the mapper on successful retrieval.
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
