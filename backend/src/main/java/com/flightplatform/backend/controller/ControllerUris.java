package com.flightplatform.backend.controller;

import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import java.net.URI;

final class ControllerUris {
    private ControllerUris() { }
    static URI location(Object id) {
        return ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(id).toUri();
    }
}
