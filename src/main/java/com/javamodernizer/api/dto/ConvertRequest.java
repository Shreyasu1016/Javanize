package com.javamodernizer.api.dto;

import java.util.List;

/**
 * Request body for {@code POST /convert}.
 * <p>
 * {@code enabledRules} is optional: when omitted or null every rule compatible
 * with {@code targetVersion} runs. An empty list runs no rules.
 */
public class ConvertRequest {

    private String code;
    private Integer targetVersion;
    private List<String> enabledRules;

    public ConvertRequest() {
    }

    public ConvertRequest(String code, Integer targetVersion, List<String> enabledRules) {
        this.code = code;
        this.targetVersion = targetVersion;
        this.enabledRules = enabledRules;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public Integer getTargetVersion() {
        return targetVersion;
    }

    public void setTargetVersion(Integer targetVersion) {
        this.targetVersion = targetVersion;
    }

    public List<String> getEnabledRules() {
        return enabledRules;
    }

    public void setEnabledRules(List<String> enabledRules) {
        this.enabledRules = enabledRules;
    }
}
