package com.hbr.planner.server.web;

import com.hbr.planner.server.storage.RotationDto;
import com.hbr.planner.server.storage.RotationRepository;
import com.hbr.planner.server.storage.SaveRotationRequest;
import java.util.List;
import java.util.NoSuchElementException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 轴管理接口。 */
@RestController
@RequestMapping("/api/v1/rotations")
public class RotationController {

    private final RotationRepository repository;

    public RotationController(RotationRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public List<RotationDto> list(@RequestParam(required = false) String presetId) {
        return repository.findAll(presetId);
    }

    @GetMapping("/{id}")
    public RotationDto get(@PathVariable String id) {
        return repository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("未找到轴: " + id));
    }

    @PostMapping
    public RotationDto save(@RequestBody SaveRotationRequest request) {
        return repository.save(request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        if (repository.deleteById(id) == 0) {
            throw new NoSuchElementException("未找到轴: " + id);
        }
        return ResponseEntity.noContent().build();
    }
}
