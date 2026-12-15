package io.spring.cloud.samples.animalrescue.backend.security;

import java.security.Principal;
import java.util.List;
import java.util.Set;

import reactor.core.publisher.Mono;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Who works for the animal rescue. Everyone else, signed in or not, is a potential adopter.
 * A list of usernames (animal-rescue.employees, overridable from the config server) keeps this independent of the
 * identity provider: the username comes from the sign-in (form login locally, the gateway's ClaimHeader on Tanzu Platform).
 */
@Component
public class Employees {

	private final Set<String> usernames;

	public Employees(@Value("${animal-rescue.employees:alice}") List<String> usernames) {
		this.usernames = Set.copyOf(usernames.stream().map(String::trim).filter(name -> !name.isEmpty()).toList());
	}

	public boolean isEmployee(String username) {
		return username != null && usernames.contains(username);
	}

	/** For the current caller; false when nobody is signed in. */
	public Mono<Boolean> isEmployee(Mono<Principal> principal) {
		return principal.map(p -> isEmployee(p.getName())).defaultIfEmpty(false);
	}
}
