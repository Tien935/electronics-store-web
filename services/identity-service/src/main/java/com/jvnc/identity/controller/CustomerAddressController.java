package com.jvnc.identity.controller;

import com.jvnc.identity.service.CustomerAddressService;
import com.jvnc.identity.service.CustomerAddressService.AddressResponse;
import com.jvnc.identity.service.CustomerAddressService.SaveAddressRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/account/addresses")
public class CustomerAddressController {

    private final CustomerAddressService service;

    public CustomerAddressController(CustomerAddressService service) {
        this.service = service;
    }

    @GetMapping("/default")
    public ResponseEntity<AddressResponse> getDefault(
            @AuthenticationPrincipal Jwt jwt
    ) {
        return service.findDefault(Long.parseLong(jwt.getSubject()))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping("/default")
    public AddressResponse saveDefault(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody SaveAddressRequest request
    ) {
        return service.saveDefault(Long.parseLong(jwt.getSubject()), request);
    }

    @DeleteMapping("/default")
    public ResponseEntity<Void> deleteDefault(
            @AuthenticationPrincipal Jwt jwt
    ) {
        service.deleteDefault(Long.parseLong(jwt.getSubject()));
        return ResponseEntity.noContent().build();
    }
}