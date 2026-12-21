package com.javamodernizer.api.dto;

import java.util.List;

/**
 * Response body for {@code POST /convert-project}: one result per submitted
 * file (in request order) and aggregate counters.
 */
public record ConvertProjectResponse(List<ProjectFileResult> files,
                                     ProjectConversionSummary summary) {
}
