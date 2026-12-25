package com.ticketbooking;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/** One page of a list. {@code totalCount} counts the items on every page, not just this one. */
public record PageResponse<T>(List<T> items, @Schema(example = "0") int page, @Schema(example = "20") int size,
		@Schema(example = "1") long totalCount) {

	/** A larger requested size is lowered to this, so one request cannot load a whole table. */
	public static final int MAX_SIZE = 50;

}
