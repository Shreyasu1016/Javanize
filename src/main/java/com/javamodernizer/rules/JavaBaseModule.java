package com.javamodernizer.rules;

import java.util.Set;

/**
 * Facts about the {@code java.base} module on Java 25, shared by the module
 * import and compact source file rules.
 */
final class JavaBaseModule {

    /** Unqualified packages exported by {@code java.base} in Java 25. */
    static final Set<String> EXPORTED_PACKAGES = Set.of(
            "java.io", "java.lang", "java.lang.annotation", "java.lang.classfile",
            "java.lang.classfile.attribute", "java.lang.classfile.constantpool",
            "java.lang.classfile.instruction", "java.lang.constant", "java.lang.foreign",
            "java.lang.invoke", "java.lang.module", "java.lang.ref", "java.lang.reflect",
            "java.lang.runtime", "java.math", "java.net", "java.net.spi", "java.nio",
            "java.nio.channels", "java.nio.channels.spi", "java.nio.charset", "java.nio.charset.spi",
            "java.nio.file", "java.nio.file.attribute", "java.nio.file.spi", "java.security",
            "java.security.cert", "java.security.interfaces", "java.security.spec", "java.text",
            "java.text.spi", "java.time", "java.time.chrono", "java.time.format", "java.time.temporal",
            "java.time.zone", "java.util", "java.util.concurrent", "java.util.concurrent.atomic",
            "java.util.concurrent.locks", "java.util.function", "java.util.jar", "java.util.random",
            "java.util.regex", "java.util.spi", "java.util.stream", "java.util.zip", "javax.crypto",
            "javax.crypto.interfaces", "javax.crypto.spec", "javax.net", "javax.net.ssl",
            "javax.security.auth", "javax.security.auth.callback", "javax.security.auth.login",
            "javax.security.auth.spi", "javax.security.auth.x500", "javax.security.cert");

    /**
     * Simple type names that exist in more than one exported {@code java.base}
     * package, so an on-demand module import could make them ambiguous.
     */
    static final Set<String> AMBIGUOUS_SIMPLE_NAMES = Set.of(
            "Annotation", "Attributes", "Certificate", "CertificateEncodingException",
            "CertificateException", "CertificateExpiredException", "CertificateNotYetValidException",
            "CertificateParsingException", "Configuration", "FileSystem", "JarVerifier",
            "PermissionsEnumerator", "Proxy", "Ser", "Signature", "Tripwire", "X509Certificate");

    private JavaBaseModule() {
    }

    static boolean isExportedPackage(String packageName) {
        return EXPORTED_PACKAGES.contains(packageName);
    }
}
