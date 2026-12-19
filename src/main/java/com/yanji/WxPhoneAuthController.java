package com.yanji;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/bird/v1/auth")
public class WxPhoneAuthController {
    private final WxPhoneAuthService service;
    public WxPhoneAuthController(WxPhoneAuthService service) { this.service = service; }
    public record Body(@NotBlank @Size(max=512) String code, @NotBlank @Size(max=512) String phoneCode, @Size(max=16) String envVersion) {}
    @PostMapping("/wx-phone-login")
    public WxPhoneAuthService.Result login(@Valid @RequestBody Body body) { return service.login(body.code(), body.phoneCode(), body.envVersion()); }
}
