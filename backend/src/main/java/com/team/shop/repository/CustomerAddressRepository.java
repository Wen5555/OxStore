package com.team.shop.repository;

import com.team.shop.entity.CustomerAddress;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 地址簿查询（C-002）。锁顺序：先 {@code CustomerRepository.findByIdForUpdate} 锁客户行，再用本类的
 * {@code ...ForUpdate} 方法锁本人地址行；首条默认、切换默认、删除都在客户锁内串行，锁内重新读取，
 * 不依赖锁前缓存。商品维护只锁商品，不得持商品锁后反向获取客户锁。
 */
public interface CustomerAddressRepository extends JpaRepository<CustomerAddress, Long> {

    /** 本人地址簿（不截断），ID 升序稳定。 */
    List<CustomerAddress> findByCustomerIdOrderByIdAsc(Long customerId);

    Optional<CustomerAddress> findByIdAndCustomerId(Long id, Long customerId);

    long countByCustomerId(Long customerId);

    /** 锁住本人全部地址行（按 ID 升序，固定加锁顺序）。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CustomerAddress a where a.customer.id = :customerId order by a.id asc")
    List<CustomerAddress> findAllByCustomerIdForUpdate(@Param("customerId") Long customerId);

    /** 锁住本人的一条地址；他人地址返回空，调用方据此回“无权操作”。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CustomerAddress a where a.id = :id and a.customer.id = :customerId")
    Optional<CustomerAddress> findByIdAndCustomerIdForUpdate(@Param("id") Long id, @Param("customerId") Long customerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CustomerAddress a where a.customer.id = :customerId and a.defaultAddress = true")
    Optional<CustomerAddress> findDefaultByCustomerIdForUpdate(@Param("customerId") Long customerId);

    /**
     * 取消本人当前默认。数据库“每客户至多一个默认”是唯一键，所以设新默认之前必须先调用本方法（同一事务、
     * 先于新默认的 UPDATE）；会先刷新再清空持久化上下文，调用后需重新读取地址实体。
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update CustomerAddress a set a.defaultAddress = false, a.updatedAt = :now "
            + "where a.customer.id = :customerId and a.defaultAddress = true")
    int clearDefault(@Param("customerId") Long customerId, @Param("now") LocalDateTime now);
}
