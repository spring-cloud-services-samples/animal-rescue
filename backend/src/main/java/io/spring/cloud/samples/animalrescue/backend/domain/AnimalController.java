package io.spring.cloud.samples.animalrescue.backend.domain;

import io.spring.cloud.samples.animalrescue.backend.messaging.AssessmentPublisher;
import io.spring.cloud.samples.animalrescue.backend.security.Employees;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.security.Principal;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@RestController
public class AnimalController {

	private static final Logger LOGGER = LoggerFactory.getLogger(AnimalController.class);

	private final AnimalRepository animalRepository;
	private final AdoptionRequestRepository adoptionRequestRepository;
	private final AdoptionRequestService adoptionRequests;
	private final Employees employees;
	private final AssessmentPublisher assessmentPublisher;
	private final AnimalsSettings animalsSettings;

	public AnimalController(AnimalRepository animalRepository, AdoptionRequestRepository adoptionRequestRepository,
			AdoptionRequestService adoptionRequests, Employees employees, AssessmentPublisher assessmentPublisher,
			AnimalsSettings animalsSettings) {
		this.animalRepository = animalRepository;
		this.adoptionRequestRepository = adoptionRequestRepository;
		this.adoptionRequests = adoptionRequests;
		this.employees = employees;
		this.assessmentPublisher = assessmentPublisher;
		this.animalsSettings = animalsSettings;
	}

	@GetMapping(value = "/animals", version = "1.0+")
	@Operation(
		summary = "Retrieve pets for adoption.",
		description = "Retrieve all of the animals who are up for pet adoption.",
		tags = {"pet adoption"}
	)
	public Flux<Animal> getAllAnimals(@Parameter(hidden = true) Mono<Principal> principal) {
		LOGGER.info("Received get all animals request");
		// This code is prioritized to be more readable and maintainable
		// and causes the "N+1 selects problem". Take care of referring to the code.
		return employees.isEmployee(principal).flatMapMany(employee -> animalRepository.findAll()
				.delayUntil(animal -> adoptionRequests.findByAnimal(animal.getId(), employee)
						.collect(Collectors.toSet())
						.doOnNext(animal::setAdoptionRequests)));
	}

	@GetMapping(value = "/animals", version = "2.0")
	@Operation(
		summary = "Retrieve pets for adoption (paginated).",
		description = "Retrieve animals for adoption with pagination support.",
		tags = {"pet adoption"}
	)
	public Mono<AnimalPage> getAnimalsPaginated(
		@RequestParam(defaultValue = "0") int page,
		@RequestParam(name = "size", required = false) Integer requestedSize,
		@Parameter(hidden = true) Mono<Principal> principal
	) {
		int size = animalsSettings.pageSize(requestedSize);
		LOGGER.info("Received paginated get animals request (page={}, size={})", page, size);
		Mono<Long> countMono = animalRepository.count();
		Mono<List<Animal>> animalsMono = employees.isEmployee(principal).flatMap(employee -> animalRepository.findAll()
			.skip((long) page * size)
			.take(size)
			.delayUntil(animal -> adoptionRequests.findByAnimal(animal.getId(), employee)
				.collect(Collectors.toSet())
				.doOnNext(animal::setAdoptionRequests))
			.collectList());

		return Mono.zip(countMono, animalsMono)
			.map(tuple -> {
				long totalCount = tuple.getT1();
				List<Animal> animals = tuple.getT2();
				boolean hasMore = (long) (page + 1) * size < totalCount;
				return new AnimalPage(animals, totalCount, hasMore);
			});
	}

	@PostMapping(value = "/animals/{id}/adoption-requests", version = "1.0+")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(
		summary = "Pet adoption API",
		description = "Create pet adoption requests.",
		tags = {"pet adoption"},
		responses = {
			@ApiResponse(
				content = @Content(mediaType = "application/json",
					schema = @Schema(implementation = AdoptionRequest.class))),
			@ApiResponse(responseCode = "201", description = "Adoption request created successfully.")
		}
	)
	public Mono<Void> submitAdoptionRequest(
		Principal principal,
		@PathVariable("id") Long animalId,
		@RequestBody AdoptionRequest adoptionRequest
	) {
		LOGGER.info("Received submit adoption request from {}", principal.getName());
		if (employees.isEmployee(principal.getName())) {
			return Mono.error(new AccessDeniedException("Animal Rescue employees cannot adopt animals"));
		}
		adoptionRequest.setAnimal(animalId);
		adoptionRequest.setAdopterName(principal.getName());
		adoptionRequest.setRevision(1);
		return animalRepository
				.findById(animalId)
				.switchIfEmpty(Mono.error(() -> new IllegalArgumentException(String.format("Animal with id %s doesn't exist!", animalId))))
				.flatMap(animal -> adoptionRequestRepository.save(adoptionRequest)
						.doOnNext(saved -> assessmentPublisher.publish(saved, animal)))
				.then();
	}

	@PutMapping(value = "/animals/{animalId}/adoption-requests/{adoptionRequestId}", version = "1.0+")
	@Operation(
		summary = "Pet adoption API",
		description = "Update pet adoption requests.",
		tags = {"pet adoption"}
	)
	public Mono<Void> editAdoptionRequest(
		Principal principal,
		@PathVariable("animalId") Long animalId,
		@PathVariable("adoptionRequestId") Long adoptionRequestId,
		@RequestBody AdoptionRequest adoptionRequest
	) {
		LOGGER.info("Received edit adoption request");
		if (employees.isEmployee(principal.getName())) {
			return Mono.error(new AccessDeniedException("Animal Rescue employees cannot adopt animals"));
		}
		return animalRepository
				.findById(animalId)
				.switchIfEmpty(Mono.error(() -> new IllegalArgumentException(String.format("Animal with id %s doesn't exist!", animalId))))
				.flatMapMany(animal -> adoptionRequestRepository.findByAnimal(animalId)
						.filter(ar -> ar.getId().equals(adoptionRequestId))
						.switchIfEmpty(Mono.error(() -> new IllegalArgumentException(String.format("AdoptionRequest with id %s doesn't exist!",
								adoptionRequestId))))
						.doOnNext(existing -> {
							if (!existing.getAdopterName().equals(principal.getName())) {
								throw new AccessDeniedException(String.format("User %s has cannot delete user %s's adoption request",
										principal.getName(), existing.getAdopterName()));
							}
							if (!Objects.equals(existing.getNotes(), adoptionRequest.getNotes())) {
								existing.setRevision(existing.getRevision() + 1);
							}
							existing.setEmail(adoptionRequest.getEmail());
							existing.setNotes(adoptionRequest.getNotes());
						})
						.flatMap(adoptionRequestRepository::save)
						.doOnNext(saved -> assessmentPublisher.publish(saved, animal)))
				.then();
	}

	@DeleteMapping(value = "/animals/{animalId}/adoption-requests/{adoptionRequestId}", version = "1.0+")
	@Operation(
		summary = "Pet adoption API",
		description = "Delete pet adoption requests.",
		tags = {"pet adoption"}
	)
	public Mono<Void> deleteAdoptionRequest(
		Principal principal,
		@PathVariable("animalId") Long animalId,
		@PathVariable("adoptionRequestId") Long adoptionRequestId
	) {
		LOGGER.info("Received delete adoption request from {}", principal.getName());
		return animalRepository
				.findById(animalId)
				.switchIfEmpty(Mono.error(() -> new IllegalArgumentException(String.format("Animal with id %s doesn't exist!", animalId))))
				.thenMany(adoptionRequestRepository.findByAnimal(animalId)
						.filter(ar -> ar.getId().equals(adoptionRequestId))
						.switchIfEmpty(Mono.error(() -> new IllegalArgumentException(String.format("AdoptionRequest with id %s doesn't exist!",
								adoptionRequestId))))
						.doOnNext(existing -> {
							if (!existing.getAdopterName().equals(principal.getName())) {
								throw new AccessDeniedException(String.format("User %s has cannot delete user %s's adoption request",
										principal.getName(), existing.getAdopterName()));
							}
						})
						.flatMap(adoptionRequestRepository::delete))
				.then();
	}

	@ExceptionHandler({AccessDeniedException.class})
	public ResponseEntity<String> handleAccessDeniedException(Exception e) {
		return new ResponseEntity<>(e.getMessage(), new HttpHeaders(), HttpStatus.FORBIDDEN);
	}

	@ExceptionHandler({IllegalArgumentException.class})
	public ResponseEntity<String> handleIllegalArgumentException(Exception e) {
		return new ResponseEntity<>(e.getMessage(), new HttpHeaders(), HttpStatus.BAD_REQUEST);
	}

}
