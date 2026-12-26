package com.hbr.planner.server.web;

import com.hbr.planner.model.CatalogIndexResponse;
import com.hbr.planner.server.data.MasterDataRegistry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogController {

    private final MasterDataRegistry masterDataRegistry;

    public CatalogController(MasterDataRegistry masterDataRegistry) {
        this.masterDataRegistry = masterDataRegistry;
    }

    @GetMapping("/index")
    public CatalogIndexResponse index() {
        return masterDataRegistry.buildCatalogIndex();
    }
}
