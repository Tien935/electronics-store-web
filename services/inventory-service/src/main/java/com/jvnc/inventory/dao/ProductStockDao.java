package com.jvnc.inventory.dao;

import com.jvnc.inventory.model.ProductStock;

import java.util.Optional;
import java.util.List;

public interface ProductStockDao {

    List<ProductStock> findAll();

    Optional<ProductStock> findByProductId(Long productId);

    int insert(ProductStock stock);

    int adjustQuantityOnHand(Long productId, int change);

    int reserve(Long productId, int quantity);

    int release(Long productId, int quantity);

    int commit(Long productId, int quantity);
}