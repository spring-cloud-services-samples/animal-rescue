package io.spring.cloud.samples.animalrescue.backend.security;

import java.security.Principal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import reactor.core.publisher.Mono;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MeController {

	private final Employees employees;

	public MeController(Employees employees) {
		this.employees = employees;
	}

	@GetMapping(value = "/me", version = "1.0+")
	@Operation(
		summary = "Retrieve the current user and role",
		description = "The signed-in username and whether the user is an animal rescue employee (empty and false when nobody is signed in).",
		tags = {"sso"}
	)
	public Mono<Me> me(@Parameter(hidden = true) Mono<Principal> principal) {
		return principal
				.map(p -> new Me(p.getName(), employees.isEmployee(p.getName())))
				.defaultIfEmpty(new Me("", false));
	}

	public record Me(String username, boolean employee) {
	}
}
