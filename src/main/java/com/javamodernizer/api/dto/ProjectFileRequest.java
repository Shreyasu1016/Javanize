package com.javamodernizer.api.dto;

/**
 * One Java source file inside a {@code POST /convert-project} request.
 * <p>
 * {@code path} is an opaque, client-supplied relative path (for example
 * {@code src/main/java/com/example/Order.java}); it is echoed back in the
 * response and is otherwise not interpreted in this slice.
 *
 * @param path relative path of the file, non-blank and unique within a request
 * @param code Java source text
 */
public record ProjectFileRequest(String path, String code) {
}
