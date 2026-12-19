package _dev.test;

import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.system.JkException;
import dev.jeka.plugins.checkstyle.JkCheckstyle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class JkCheckstyleTest {

    static final String CLEAN_CLASS = """
            package demo;

            /**
             * A clean class.
             */
            public final class Clean {

              private Clean() {
              }

              /**
               * Returns a constant.
               */
              public static String value() {
                return "clean";
              }
            }
            """;

    // NeedBraces is reported with severity 'error' by sun_checks, 'warning' by google_checks
    static final String UNBRACED_CLASS = """
            package demo;

            /**
             * A class with an 'if' without braces.
             */
            public final class Unbraced {

              private Unbraced() {
              }

              /**
               * Returns a value.
               */
              public static String value(boolean flag) {
                if (flag) return "yes";
                return "no";
              }
            }
            """;

    static final String NEED_BRACES_CONFIG = """
            <?xml version="1.0"?>
            <!DOCTYPE module PUBLIC "-//Checkstyle//DTD Checkstyle Configuration 1.3//EN"
                    "https://checkstyle.org/dtds/configuration_1_3.dtd">
            <module name="Checker">
              <property name="severity" value="%s"/>
              <module name="SuppressionFilter">
                <property name="file" value="${config_loc}/suppressions.xml"/>
                <property name="optional" value="true"/>
              </module>
              <module name="TreeWalker">
                <module name="NeedBraces"/>
              </module>
            </module>
            """;

    static final String SUPPRESS_NEED_BRACES = """
            <?xml version="1.0"?>
            <!DOCTYPE suppressions PUBLIC "-//Checkstyle//DTD SuppressionFilter Configuration 1.2//EN"
                    "https://checkstyle.org/dtds/suppressions_1_2.dtd">
            <suppressions>
              <suppress checks="NeedBraces" files="Unbraced\\.java"/>
            </suppressions>
            """;

    @TempDir
    Path baseDir;

    // With JeKa 0.11.74, the default Ivy engine fails with NoClassDefFoundError in the JVM forked by 'base: test',
    // where Ivy is not on the classpath. The native engine, the default after 0.11.74, works there.
    // The KBean runs in the JeKa process, where both engines work: CheckstyleKBeanTest runs it with the default one.
    @BeforeAll
    static void beforeAll() {
        System.setProperty("jeka.dep.engine", "native");
    }

    // A resolver failing on any download: proves that Checkstyle is not fetched
    private static final JkDependencyResolver OFFLINE_RESOLVER =
            JkDependencyResolver.of(JkRepo.of("http://localhost:1/no-repo"));

    @Test
    void run_noJavaFile_returnsEmptyResultWithoutDownloading() throws IOException {
        write("src/README.txt", "not java");

        JkCheckstyle.Result result = JkCheckstyle.of(OFFLINE_RESOLVER).run(baseDir, sources(), reportDir());

        assertEquals(0, result.errors());
        assertEquals(0, result.warnings());
        assertNull(result.xmlReport());
    }

    @Test
    void result_exceeds_anyErrorOrTooManyWarnings() {
        assertFalse(new JkCheckstyle.Result(0, 0, null).exceeds(0));
        assertTrue(new JkCheckstyle.Result(1, 0, null).exceeds(10));
        assertTrue(new JkCheckstyle.Result(0, 3, null).exceeds(2));
        assertFalse(new JkCheckstyle.Result(0, 3, null).exceeds(3));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "JEKA_RUN_SLOW_TEST", matches = "true")
    void run_cleanSources_passesAndWritesReports() throws IOException {
        write("src/demo/Clean.java", CLEAN_CLASS);

        JkCheckstyle.Result result = checkstyle().run(baseDir, sources(), reportDir());

        assertEquals(0, result.errors());
        assertEquals(0, result.warnings());
        assertTrue(Files.exists(reportDir().resolve("checkstyle-report.xml")));
        assertTrue(Files.exists(reportDir().resolve("checkstyle-report.html")));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "JEKA_RUN_SLOW_TEST", matches = "true")
    void run_builtInConfigWithWarnings_failsOverMaxWarnings() throws IOException {
        write("src/demo/Unbraced.java", UNBRACED_CLASS);

        JkException exception = assertThrows(JkException.class,
                () -> checkstyle().run(baseDir, sources(), reportDir()));
        assertTrue(exception.getMessage().contains("1 warning(s)"), exception.getMessage());

        JkCheckstyle.Result result = checkstyle().setMaxWarnings(1).run(baseDir, sources(), reportDir());
        assertEquals(0, result.errors());
        assertEquals(1, result.warnings());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "JEKA_RUN_SLOW_TEST", matches = "true")
    void run_errorsAndNoFailOnViolation_returnsErrors() throws IOException {
        write("src/demo/Unbraced.java", UNBRACED_CLASS);
        write("config/checkstyle/checkstyle.xml", NEED_BRACES_CONFIG.formatted("error"));

        assertThrows(JkException.class,
                () -> checkstyle().setMaxWarnings(100).run(baseDir, sources(), reportDir()));

        JkCheckstyle.Result result = checkstyle().setFailOnViolation(false).run(baseDir, sources(), reportDir());
        assertEquals(1, result.errors());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "JEKA_RUN_SLOW_TEST", matches = "true")
    void run_suppressionFileInConfigDir_isAppliedAndTracked() throws IOException {
        write("src/demo/Unbraced.java", UNBRACED_CLASS);
        write("config/checkstyle/checkstyle.xml", NEED_BRACES_CONFIG.formatted("error"));
        write("config/checkstyle/suppressions.xml", SUPPRESS_NEED_BRACES);

        assertEquals(0, checkstyle().run(baseDir, sources(), reportDir()).errors());

        // A change in the config dir is an input change: Checkstyle runs again
        Files.delete(baseDir.resolve("config/checkstyle/suppressions.xml"));
        JkCheckstyle.Result result = checkstyle().setFailOnViolation(false).run(baseDir, sources(), reportDir());
        assertEquals(1, result.errors());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "JEKA_RUN_SLOW_TEST", matches = "true")
    void run_unchangedInputs_reusesReportWithoutRunningCheckstyle() throws IOException {
        write("src/demo/Unbraced.java", UNBRACED_CLASS);
        JkCheckstyle.Result first = checkstyle().setFailOnViolation(false).run(baseDir, sources(), reportDir());
        assertEquals(1, first.warnings());

        // A report that Checkstyle would not produce: it is evaluated only if Checkstyle doesn't run again
        String fakeReport = Files.readString(first.xmlReport()).replace("severity=\"warning\"", "severity=\"error\"");
        Files.writeString(first.xmlReport(), fakeReport);
        JkCheckstyle.Result reused = checkstyle().setFailOnViolation(false).run(baseDir, sources(), reportDir());
        assertEquals(1, reused.errors());
        assertEquals(0, reused.warnings());

        // A source change is an input change: Checkstyle runs again
        write("src/demo/Clean.java", CLEAN_CLASS);
        JkCheckstyle.Result rerun = checkstyle().setFailOnViolation(false).run(baseDir, sources(), reportDir());
        assertEquals(0, rerun.errors());
        assertEquals(1, rerun.warnings());

        // So is a version change
        Files.writeString(first.xmlReport(), fakeReport);
        JkCheckstyle.Result otherVersion = checkstyle().setVersion("14.4.0").setFailOnViolation(false)
                .run(baseDir, sources(), reportDir());
        assertEquals(0, otherVersion.errors());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "JEKA_RUN_SLOW_TEST", matches = "true")
    void run_unparsableSource_fails() throws IOException {
        write("src/demo/Broken.java", "package demo;\npublic class {\n");

        JkException exception = assertThrows(JkException.class,
                () -> checkstyle().setFailOnViolation(false).run(baseDir, sources(), reportDir()));
        assertTrue(exception.getMessage().startsWith("Checkstyle failed"), exception.getMessage());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "JEKA_RUN_SLOW_TEST", matches = "true")
    void run_missingConfig_fails() throws IOException {
        write("src/demo/Clean.java", CLEAN_CLASS);

        JkException exception = assertThrows(JkException.class,
                () -> checkstyle().setConfig("missing.xml").run(baseDir, sources(), reportDir()));
        assertTrue(exception.getMessage().contains("missing.xml"), exception.getMessage());
    }

    private static JkCheckstyle checkstyle() {
        return JkCheckstyle.of(JkDependencyResolver.of(JkRepo.ofMavenCentral()));
    }

    private JkPathTreeSet sources() {
        return JkPathTreeSet.ofRoots(baseDir.resolve("src"));
    }

    private Path reportDir() {
        return baseDir.resolve("jeka-output/checkstyle");
    }

    private void write(String relativePath, String content) throws IOException {
        Path file = baseDir.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

}
