package com.nexus.shield.sample.controller;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.nexus.shield.core.annotation.Shielded;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;


/**
 * Sample REST controller demonstrating nexus-shield integration.
 * {@code /api/public/hello} is unshielded; {@code /api/secure/echo} requires
 * full payload encryption via the {@link com.nexus.shield.core.annotation.Shielded} annotation.
 */
@RestController
public class SampleController {
    
    @GetMapping("/api/public/hello")
    public ResponseEntity<Map<String,String>> hello() {
        return ResponseEntity.ok().body(Map.of("Message", "Hello"));
    }

    @PostMapping("/api/secure/echo")
    @Shielded
    public ResponseEntity<Map<String, Object>> echo(@RequestBody Map<String, Object> request) {
       return ResponseEntity.ok(request);
    }
    
}
