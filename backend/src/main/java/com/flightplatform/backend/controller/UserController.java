package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.DtoMapper;
import com.flightplatform.backend.dto.EntityMapper;
import com.flightplatform.backend.dto.UserDtos;
import com.flightplatform.backend.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;
    private final com.flightplatform.backend.security.AuthorizationService authorization;

    @GetMapping public List<UserDtos.Response> getAll() { return userService.getAll().stream().map(DtoMapper::user).toList(); }
    @GetMapping("/{id}") public UserDtos.Response getById(@PathVariable Long id) { return DtoMapper.user(userService.getById(id)); }
    @GetMapping("/by-email") public UserDtos.Response getByEmail(@RequestParam String email) { return DtoMapper.user(userService.getByEmail(email)); }
    @PostMapping public ResponseEntity<UserDtos.Response> create(@Valid @RequestBody UserDtos.CreateRequest request) {
        UserDtos.Response response = DtoMapper.user(userService.create(EntityMapper.user(request)));
        return ResponseEntity.created(ControllerUris.location(response.id())).body(response);
    }
    @PutMapping("/{id}") public UserDtos.Response update(@PathVariable Long id, @Valid @RequestBody UserDtos.UpdateRequest request) {
        return DtoMapper.user(userService.update(id, EntityMapper.user(request), authorization.currentUserId()));
    }
}
