package com.yanji;

import java.util.*;
import org.springframework.web.bind.annotation.*;

/** RuoYi-compatible dictionary management endpoints (/admin/v1/system/dict/...). */
@RestController
@RequestMapping("/admin/v1/system/dict")
public class AdminDictController {
    private final AdminDictService service;

    public AdminDictController(AdminDictService service) {
        this.service = service;
    }

    @GetMapping("/type/list")
    public Object listTypes(
        @RequestParam(required = false) String dictName,
        @RequestParam(required = false) String dictType,
        @RequestParam(required = false) String status,
        @RequestParam(defaultValue = "1") int pageNum,
        @RequestParam(defaultValue = "10") int pageSize
    ) {
        return service.listTypes(dictName, dictType, status, pageNum, pageSize);
    }

    @GetMapping("/type/optionselect")
    public Object optionSelect() {
        return service.optionSelect();
    }

    @GetMapping("/type/{dictId}")
    public Object getType(@PathVariable long dictId) {
        return service.getType(dictId);
    }

    @PostMapping("/type")
    public Object createType(@RequestBody Map<String, Object> body) {
        return service.createType(body);
    }

    @PutMapping("/type")
    public Object updateType(@RequestBody Map<String, Object> body) {
        return service.updateType(body);
    }

    @DeleteMapping("/type/refreshCache")
    public Object refreshCache() {
        return service.refreshCache();
    }

    @DeleteMapping("/type/{dictIds}")
    public Object deleteTypes(@PathVariable List<Long> dictIds) {
        return service.deleteTypes(dictIds);
    }

    @GetMapping("/data/list")
    public Object listData(
        @RequestParam(required = false) String dictType,
        @RequestParam(required = false) String dictLabel,
        @RequestParam(required = false) String status,
        @RequestParam(defaultValue = "1") int pageNum,
        @RequestParam(defaultValue = "10") int pageSize
    ) {
        return service.listData(dictType, dictLabel, status, pageNum, pageSize);
    }

    @GetMapping("/data/type/{dictType}")
    public Object dataByType(@PathVariable String dictType) {
        return service.dataByType(dictType);
    }

    @GetMapping("/data/{dictCode}")
    public Object getData(@PathVariable long dictCode) {
        return service.getData(dictCode);
    }

    @PostMapping("/data")
    public Object createData(@RequestBody Map<String, Object> body) {
        return service.createData(body);
    }

    @PutMapping("/data")
    public Object updateData(@RequestBody Map<String, Object> body) {
        return service.updateData(body);
    }

    @DeleteMapping("/data/{dictCodes}")
    public Object deleteData(@PathVariable List<Long> dictCodes) {
        return service.deleteData(dictCodes);
    }
}
