package com.ticketbooking;

import java.util.List;

/** One page of a list. {@code totalCount} counts the items on every page, not just this one. */
public record PageResponse<T>(List<T> items, int page, int size, long totalCount) {

	/** A larger requested size is lowered to this, so one request cannot load a whole table. */
	public static final int MAX_SIZE = 50;

}
