package com.ticketbooking.auth;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The signup, login, refresh and logout endpoints. Checks the shape of each request and
 * leaves the decisions to {@link AuthService}.
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth")
class AuthController {

	private final AuthService authService;

	AuthController(AuthService authService) {
		this.authService = authService;
	}

	record SignupRequest(@Schema(example = "asha@example.com") @NotBlank @Email @Size(max = 254) String email,
			@Schema(example = "correct-horse-battery") @NotNull @Size(min = 8, max = 72,
					message = "must be 8 to 72 characters long") String password) {
	}

	record LoginRequest(@Schema(example = "asha@example.com") @NotNull String email,
			@Schema(example = "correct-horse-battery") @NotNull String password) {
	}

	record RefreshRequest(@Schema(example = "q3Zk0n1v...") @NotNull String refreshToken) {
	}

	record UserResponse(@Schema(example = "42") long id, @Schema(example = "asha@example.com") String email,
			@Schema(example = "USER") Role role) {
	}

	@PostMapping("/signup")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create an account")
	@ApiResponse(responseCode = "409", description = "Email is already registered")
	UserResponse signup(@Valid @RequestBody SignupRequest request) {
		var user = authService.signup(request.email(), request.password());
		return new UserResponse(user.getId(), user.getEmail(), user.getRole());
	}

	@PostMapping("/login")
	@Operation(summary = "Get an access token and a refresh token")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "401", description = "Invalid email or password")
	TokenResponse login(@Valid @RequestBody LoginRequest request) {
		return authService.login(request.email(), request.password());
	}

	@PostMapping("/refresh")
	@Operation(summary = "Swap a refresh token for new tokens",
			description = "Each refresh token works once. Reusing one cancels every token from that login.")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "401", description = "Invalid refresh token")
	TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
		return authService.refresh(request.refreshToken());
	}

	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Cancel the refresh tokens from this login")
	void logout(@Valid @RequestBody RefreshRequest request) {
		authService.logout(request.refreshToken());
	}

}
