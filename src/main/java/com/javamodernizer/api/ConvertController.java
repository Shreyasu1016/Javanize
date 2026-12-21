package com.javamodernizer.api;

import com.javamodernizer.api.dto.ConvertProjectRequest;
import com.javamodernizer.api.dto.ConvertProjectResponse;
import com.javamodernizer.api.dto.ConvertRequest;
import com.javamodernizer.api.dto.ConvertResponse;
import com.javamodernizer.engine.ConversionOutcome;
import com.javamodernizer.service.ConversionService;
import com.javamodernizer.service.ProjectConversionService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * JSON conversion endpoints:
 * <ul>
 *   <li>{@code POST /convert} - one Java source file.</li>
 *   <li>{@code POST /convert-project} - a batch of Java source files, each
 *       converted independently.</li>
 * </ul>
 * A successful conversion returns HTTP 200, including when a source could not
 * be parsed (then {@code convertedCode} is empty and {@code errors} explains
 * where and why). Request validation failures use 4xx status codes with the
 * same JSON body shape.
 */
@RestController
public class ConvertController {

    private final ConversionService conversionService;
    private final ProjectConversionService projectConversionService;

    public ConvertController(ConversionService conversionService,
                             ProjectConversionService projectConversionService) {
        this.conversionService = conversionService;
        this.projectConversionService = projectConversionService;
    }

    @PostMapping(value = "/convert", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ConvertResponse convert(@RequestBody(required = false) ConvertRequest request) {
        ConversionOutcome outcome = conversionService.convert(request);
        return ConvertResponse.from(outcome);
    }

    @PostMapping(value = "/convert-project", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ConvertProjectResponse convertProject(@RequestBody(required = false) ConvertProjectRequest request) {
        return projectConversionService.convert(request);
    }
}
