package com.javamodernizer.service;

import com.javamodernizer.api.ApiException;
import com.javamodernizer.api.dto.ConvertProjectRequest;
import com.javamodernizer.api.dto.ConvertProjectResponse;
import com.javamodernizer.api.dto.ProjectConversionSummary;
import com.javamodernizer.api.dto.ProjectFileRequest;
import com.javamodernizer.api.dto.ProjectFileResult;
import com.javamodernizer.engine.ConversionError;
import com.javamodernizer.engine.ConversionOutcome;
import com.javamodernizer.engine.TransformationEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Backs {@code POST /convert-project}: converts every submitted Java file
 * independently with the existing {@link TransformationEngine}.
 * <p>
 * Files are isolated from each other. A file with blank or missing source, a
 * parse failure, or an unexpected rule failure gets its own error entry while
 * the remaining files are still converted. The request as a whole is rejected
 * only for invalid shared settings (target version, rule ids) or limits.
 * <p>
 * Limits (configurable):
 * <ul>
 *   <li>{@code app.project.max-total-bytes} (default 1,048,576 = 1 MB) - the
 *       summed UTF-8 size of all {@code code} fields, answered with HTTP 413;</li>
 *   <li>{@code app.project.max-files} (default 200) - maximum file entries.</li>
 * </ul>
 * Rate limiting is applied by the shared per-IP filter to this endpoint as
 * well.
 */
@Service
public class ProjectConversionService {

    private static final Logger log = LoggerFactory.getLogger(ProjectConversionService.class);

    /** Maximum accepted length of a single path, in characters. */
    static final int MAX_PATH_LENGTH = 512;

    private final TransformationEngine engine;
    private final ConversionService conversionService;
    private final int maxTotalBytes;
    private final int maxFiles;

    public ProjectConversionService(TransformationEngine engine,
                                    ConversionService conversionService,
                                    @Value("${app.project.max-total-bytes:1048576}") int maxTotalBytes,
                                    @Value("${app.project.max-files:200}") int maxFiles) {
        this.engine = engine;
        this.conversionService = conversionService;
        this.maxTotalBytes = maxTotalBytes;
        this.maxFiles = maxFiles;
    }

    public ConvertProjectResponse convert(ConvertProjectRequest request) {
        if (request == null) {
            throw badRequest("Request body is required.");
        }
        int targetVersion = conversionService.requireSupportedTargetVersion(request.targetVersion());
        Set<String> enabledRules = conversionService.resolveRules(request.enabledRules());
        List<ProjectFileRequest> files = request.files();
        if (files == null || files.isEmpty()) {
            throw badRequest("Field 'files' is required and must contain at least one {path, code} entry.");
        }
        if (files.size() > maxFiles) {
            throw badRequest("Too many files (" + files.size() + "). The maximum is " + maxFiles
                    + " files per project request.");
        }

        Set<String> paths = new LinkedHashSet<>();
        long totalBytes = 0;
        for (ProjectFileRequest file : files) {
            if (file == null) {
                throw badRequest("Field 'files' must not contain null entries.");
            }
            String path = file.path();
            if (path == null || path.isBlank()) {
                throw badRequest("Every file entry must have a non-blank 'path'.");
            }
            if (path.length() > MAX_PATH_LENGTH) {
                throw badRequest("File path is too long (" + path.length() + " characters). The maximum is "
                        + MAX_PATH_LENGTH + " characters.");
            }
            if (path.indexOf('\0') >= 0) {
                throw badRequest("File paths must not contain NUL characters.");
            }
            if (!paths.add(path)) {
                throw badRequest("Duplicate file path: '" + path + "'. Every entry must have a unique path.");
            }
            if (file.code() != null) {
                totalBytes += file.code().getBytes(StandardCharsets.UTF_8).length;
            }
        }
        if (totalBytes > maxTotalBytes) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, ConversionError.of(
                    "Project input is too large (" + totalBytes + " bytes). The maximum supported total input is "
                            + maxTotalBytes + " bytes (1 MB)."));
        }

        List<ProjectFileResult> results = new ArrayList<>(files.size());
        for (ProjectFileRequest file : files) {
            results.add(convertFile(file, targetVersion, enabledRules));
        }
        return new ConvertProjectResponse(List.copyOf(results), ProjectConversionSummary.from(results));
    }

    private ProjectFileResult convertFile(ProjectFileRequest file, int targetVersion, Set<String> enabledRules) {
        String path = file.path();
        String code = file.code();
        if (code == null) {
            return ProjectFileResult.failure(path, ConversionError.of(
                    "Field 'code' is required and must contain Java source text."));
        }
        if (code.isBlank()) {
            return ProjectFileResult.failure(path, ConversionError.of("No Java code was provided."));
        }
        try {
            ConversionOutcome outcome = engine.convert(code, targetVersion, enabledRules);
            return ProjectFileResult.from(path, outcome);
        } catch (RuntimeException ex) {
            // One file must never abort the batch: report it and continue.
            log.warn("Project conversion failed for '{}': {}", path, ex.toString());
            return ProjectFileResult.failure(path, ConversionError.of(
                    "Unexpected error while converting this file. The other files were still processed."));
        }
    }

    private ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ConversionError.of(message));
    }
}
