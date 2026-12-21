package com.javamodernizer.api.dto;

import java.util.List;

/**
 * Request body for {@code POST /convert-project}.
 * <p>
 * {@code enabledRules} is optional and has the same semantics as in
 * {@code POST /convert}: omitted or null runs every rule compatible with
 * {@code targetVersion}, an empty list runs no rules.
 *
 * @param files         one entry per Java source file (at least one)
 * @param targetVersion one of 8, 11, 17, 21, 22, 23, 24 or 25
 * @param enabledRules  optional rule ids to run
 */
public record ConvertProjectRequest(List<ProjectFileRequest> files,
                                    Integer targetVersion,
                                    List<String> enabledRules) {
}
