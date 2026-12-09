package mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectPackages;
import org.junit.platform.suite.api.Suite;

@Suite
@IncludeEngines("cucumber")
@SelectPackages("features.users")
@ConfigurationParameter(
    key = "cucumber.glue",
    value = "mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi")
@ConfigurationParameter(key = "cucumber.execution.parallel.enabled", value = "false")
public class UsersAdminCucumberIT {}
