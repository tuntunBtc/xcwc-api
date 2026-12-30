package com.yanji;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NfcLaunchController {
    private final NfcLaunchService service;

    public NfcLaunchController(NfcLaunchService service) {
        this.service = service;
    }

    @GetMapping("/bird/v1/nfc/launch")
    public Map<String, Object> launch(
            @RequestParam(name = "birdCode", required = false, defaultValue = "") String birdCode,
            @RequestParam(name = "code", required = false, defaultValue = "") String code,
            @RequestParam(name = "env", required = false, defaultValue = "release") String env) {
        String effectiveCode = !birdCode.isBlank() ? birdCode : code;
        return service.resolveLaunch(effectiveCode, env);
    }
}
