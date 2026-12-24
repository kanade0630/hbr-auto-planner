package com.hbr.planner.server.web;

import com.hbr.planner.model.CatalogIndexResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogController {

    @GetMapping("/index")
    public CatalogIndexResponse index() {
        return CatalogIndexResponse.empty();
    }
}
