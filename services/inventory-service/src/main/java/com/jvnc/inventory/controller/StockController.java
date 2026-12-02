package com.jvnc.inventory.controller;

import com.jvnc.inventory.dto.request.AdjustStockRequest;
import com.jvnc.inventory.dto.request.CreateStockRequest;
import com.jvnc.inventory.dto.response.StockResponse;
import com.jvnc.inventory.service.ProductStockService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class StockController {

    private final ProductStockService stockService;

    public StockController(ProductStockService stockService) {
        this.stockService = stockService;
    }

    @GetMapping("/api/stocks/{productId}")
    public StockResponse getStock(@PathVariable Long productId) {
        return StockResponse.from(
                stockService.getByProductId(productId)
        );
    }

    @PostMapping("/api/admin/stocks")
    public ResponseEntity<StockResponse> createStock(
            @Valid @RequestBody CreateStockRequest request
    ) {
        StockResponse response = StockResponse.from(
                stockService.create(
                        request.getProductId(),
                        request.getQuantityOnHand()
                )
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    @PatchMapping("/api/admin/stocks/{productId}/adjust")
    public StockResponse adjustStock(
            @PathVariable Long productId,
            @Valid @RequestBody AdjustStockRequest request
    ) {
        return StockResponse.from(
                stockService.adjustQuantity(productId, request.getChange())
        );
    }

    @GetMapping("/api/admin/stocks")
    public List<StockResponse> getAllStocks() {
        return stockService.getAll()
                .stream()
                .map(StockResponse::from)
                .toList();
    }
}