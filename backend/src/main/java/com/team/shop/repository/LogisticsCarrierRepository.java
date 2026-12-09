package com.team.shop.repository;

import com.team.shop.entity.LogisticsCarrier;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LogisticsCarrierRepository extends JpaRepository<LogisticsCarrier, String> {

    /** GET /logistics/carriers：预置项按 sort_order 稳定排序。 */
    List<LogisticsCarrier> findAllByOrderBySortOrderAscCodeAsc();
}
