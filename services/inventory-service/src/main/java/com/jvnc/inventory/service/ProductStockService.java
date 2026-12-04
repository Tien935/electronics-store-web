package com.jvnc.inventory.service;

import com.jvnc.inventory.model.ProductStock;
import java.util.List;

public interface ProductStockService {

    List<ProductStock> getAll();

    ProductStock getByProductId(Long productId);

    ProductStock create(Long productId, int quantityOnHand);

    ProductStock adjustQuantity(Long productId, int change);
}