package _dev.test;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.api.utils.JkUtilsSystem;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Runs the 'checkstyle' KBean with the jeka command line of the JeKa running the tests, on small projects.
 */
@EnabledIfEnvironmentVariable(named = "JEKA_RUN_SLOW_TEST", matches = "true")
class CheckstyleKBeanTest {

    private static Path jekaCmd;

    private static Path pluginClasses;

    @TempDir
    Path baseDir;

    @BeforeAll
    static void beforeAll() {
        assumeFalse(JkUtilsSystem.IS_WINDOWS, "Runs the 'jeka' shell script");
        jekaCmd = JkLocator.getJekaJarPath().getParent().resolve("jeka");
        assertTrue(Files.exists(jekaCmd), "No jeka command found at " + jekaCmd);
        pluginClasses = Paths.get(".jeka-work/jeka-src-classes").toAbsolutePath();
        assertTrue(Files.isDirectory(pluginClasses), "Run from the repo root: no " + pluginClasses);
    }

    @Test
    void projectBuild_violations_failsAfterTestsAndWritesReports() throws IOException {
        write("jeka.properties", "@project=on\n@checkstyle=on\n");
        write("src/main/java/demo/Unbraced.java", JkCheckstyleTest.UNBRACED_CLASS);

        JkProcResult result = jeka("project: build");

        String output = output(result);
        assertNotEquals(0, result.getExitCode(), output);
        assertTrue(output.contains("[WARN] src/main/java/demo/Unbraced.java:15:5:"), output);
        assertTrue(output.contains("/google_checks.xml: 0 error(s), 1 warning(s) (max allowed: 0)"), output);
        assertTrue(Files.exists(baseDir.resolve("jeka-output/checkstyle/checkstyle-report.xml")));
        assertTrue(Files.exists(baseDir.resolve("jeka-output/checkstyle/checkstyle-report.html")));
    }

    @Test
    void projectBuild_conventionalConfigAndCleanSources_passes() throws IOException {
        write("jeka.properties", "@project=on\n@checkstyle=on\n");
        write("config/checkstyle/checkstyle.xml", JkCheckstyleTest.NEED_BRACES_CONFIG.formatted("error"));
        write("src/main/java/demo/Clean.java", JkCheckstyleTest.CLEAN_CLASS);

        JkProcResult result = jeka("project: build");

        String output = output(result);
        assertEquals(0, result.getExitCode(), output);
        assertTrue(output.contains("config/checkstyle/checkstyle.xml: 0 error(s), 0 warning(s)"), output);
    }

    @Test
    void check_propertiesFromCommandLine_areApplied() throws IOException {
        write("jeka.properties", "@project=on\n");
        write("src/main/java/demo/Unbraced.java", JkCheckstyleTest.UNBRACED_CLASS);

        JkProcResult warnOnly = jeka("checkstyle: check failOnViolation=false");
        assertEquals(0, warnOnly.getExitCode(), output(warnOnly));

        JkProcResult sunChecks = jeka("checkstyle: check configFile=/sun_checks.xml maxWarnings=100");
        assertNotEquals(0, sunChecks.getExitCode(), output(sunChecks));
        assertTrue(output(sunChecks).contains("[ERROR] src/main/java/demo/Unbraced.java:15:5:"), output(sunChecks));
    }

    @Test
    void check_baseKBean_checksJekaSrcButNotPrivateDirs() throws IOException {
        write("jeka.properties", "@base=on\n");
        write("jeka-src/demo/Unbraced.java", JkCheckstyleTest.UNBRACED_CLASS);
        write("jeka-src/_dev/Unbraced2.java", JkCheckstyleTest.UNBRACED_CLASS
                .replace("package demo;", "package _dev;").replace("Unbraced", "Unbraced2"));

        JkProcResult result = jeka("checkstyle: check maxWarnings=1");

        String output = output(result);
        assertEquals(0, result.getExitCode(), output);
        assertTrue(output.contains("[WARN] jeka-src/demo/Unbraced.java:15:5:"), output);
        assertFalse(output.contains("Unbraced2"), output);
    }

    private JkProcResult jeka(String cmdLine) {
        return JkProcess.of(jekaCmd.toString())
                .setWorkingDir(baseDir)
                .addParams("-cp=" + pluginClasses)
                .addParams(JkUtilsString.parseCommandline(cmdLine))
                .setEnv("jeka.distrib.location", jekaCmd.getParent().toString())
                .setDestroyAtJvmShutdown(true)
                .setLogCommand(false)
                .setLogWithJekaDecorator(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .setFailOnError(false)
                .exec();
    }

    private static String output(JkProcResult result) {
        return result.getStdoutAsString() + result.getStderrAsString();
    }

    private void write(String relativePath, String content) throws IOException {
        Path file = baseDir.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

}
