package mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectPackages;
import org.junit.platform.suite.api.Suite;

@Suite
@IncludeEngines("cucumber")
@SelectPackages("features.sessions")
@ConfigurationParameter(
    key = "cucumber.glue",
    value = "mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration")
@ConfigurationParameter(key = "cucumber.execution.parallel.enabled", value = "false")
public class SessionsCucumberIT {}
