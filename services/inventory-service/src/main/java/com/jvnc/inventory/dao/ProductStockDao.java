package com.jvnc.inventory.dao;

import com.jvnc.inventory.model.ProductStock;

import java.util.Optional;
import java.util.List;

public interface ProductStockDao {

    List<ProductStock> findAll();

    Optional<ProductStock> findByProductId(Long productId);

    int insert(ProductStock stock);

    int adjustQuantityOnHand(Long productId, int change);
}