package com.jvnc.inventory.service.impl;

import com.jvnc.inventory.client.CatalogProductClient;
import com.jvnc.inventory.dao.ProductStockDao;
import com.jvnc.inventory.model.ProductStock;
import com.jvnc.inventory.service.ProductStockService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class ProductStockServiceImpl implements ProductStockService {

    private final ProductStockDao stockDao;
    private final CatalogProductClient catalogProductClient;

    public ProductStockServiceImpl(
            ProductStockDao stockDao,
            CatalogProductClient catalogProductClient
    ) {
        this.stockDao = stockDao;
        this.catalogProductClient = catalogProductClient;
    }

    @Override
    public List<ProductStock> getAll() {
        return stockDao.findAll();
    }

    @Override
    public ProductStock getByProductId(Long productId) {
        validateProductId(productId);

        return stockDao.findByProductId(productId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Chưa có dữ liệu tồn kho cho sản phẩm này"
                ));
    }

    @Override
    public ProductStock create(Long productId, int quantityOnHand) {
        validateProductId(productId);

        if (quantityOnHand < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Số lượng ban đầu không được âm"
            );
        }

        boolean productExists;
        try {
            productExists = catalogProductClient.existsById(productId);
        } catch (RestClientException exception) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Không thể kiểm tra sản phẩm với Catalog Service",
                    exception
            );
        }

        if (!productExists) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Sản phẩm không tồn tại trong Catalog"
            );
        }

        ProductStock stock = new ProductStock();
        stock.setProductId(productId);
        stock.setQuantityOnHand(quantityOnHand);
        stock.setReservedQuantity(0);

        try {
            stockDao.insert(stock);
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Sản phẩm đã có dữ liệu tồn kho",
                    exception
            );
        }

        return getByProductId(productId);
    }

    @Override
    public ProductStock adjustQuantity(Long productId, int change) {
        validateProductId(productId);

        if (change == 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Số lượng điều chỉnh phải khác 0"
            );
        }

        int updatedRows = stockDao.adjustQuantityOnHand(productId, change);

        if (updatedRows == 0) {
            if (stockDao.findByProductId(productId).isEmpty()) {
                throw new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Chưa có dữ liệu tồn kho cho sản phẩm này"
                );
            }

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Số lượng mới không hợp lệ hoặc thấp hơn số đã giữ"
            );
        }

        return getByProductId(productId);
    }

    private void validateProductId(Long productId) {
        if (productId == null || productId <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "ID sản phẩm phải là số nguyên dương"
            );
        }
    }
}