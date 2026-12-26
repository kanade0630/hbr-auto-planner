package com.hbr.planner.server.web;

import com.hbr.planner.server.storage.PresetDto;
import com.hbr.planner.server.storage.PresetRepository;
import com.hbr.planner.server.storage.SavePresetRequest;
import java.util.List;
import java.util.NoSuchElementException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 预设管理接口。 */
@RestController
@RequestMapping("/api/v1/presets")
public class PresetController {

    private final PresetRepository repository;

    public PresetController(PresetRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public List<PresetDto> list() {
        return repository.findAll();
    }

    @GetMapping("/{id}")
    public PresetDto get(@PathVariable String id) {
        return repository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("未找到预设: " + id));
    }

    @PostMapping
    public PresetDto save(@RequestBody SavePresetRequest request) {
        return repository.save(request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        if (repository.deleteById(id) == 0) {
            throw new NoSuchElementException("未找到预设: " + id);
        }
        return ResponseEntity.noContent().build();
    }
}
