package com.hbr.planner.server.web;

import com.hbr.planner.server.storage.CreateShareRequest;
import com.hbr.planner.server.storage.ShareDto;
import com.hbr.planner.server.storage.ShareRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 分享管理接口。 */
@RestController
@RequestMapping("/api/v1/shares")
public class ShareController {

    private final ShareRepository repository;

    public ShareController(ShareRepository repository) {
        this.repository = repository;
    }

    @PostMapping
    public ResponseEntity<ShareDto> create(@RequestBody CreateShareRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(repository.create(request));
    }

    @GetMapping("/{code}")
    public ShareDto get(@PathVariable String code) {
        return repository.findActiveByCode(code);
    }
}
