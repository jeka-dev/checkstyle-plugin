/*
 * Copyright 2014-2026  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.plugins.checkstyle;

import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.tool.JkException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Runs <a href="https://checkstyle.org">Checkstyle</a> on Java source files.<p>
 *
 * Checkstyle is downloaded on demand, with its dependencies, and runs in a forked JVM. It writes an XML report,
 * and optionally an HTML one, in the specified report dir. The run is skipped when the sources, the configuration
 * and the Checkstyle version are unchanged since the last run: the previous report is evaluated again.
 *
 * <pre><code>
 * JkCheckstyle.of(project.dependencyResolver)
 *     .setConfig("config/checkstyle/checkstyle.xml")
 *     .setMaxWarnings(10)
 *     .run(project.getBaseDir(), project.test.compilation.layout.resolveSources(),
 *          project.getOutputDir().resolve("checkstyle-test"));
 * </code></pre>
 */
public final class JkCheckstyle {

    /**
     * Checkstyle version used when none is specified.
     */
    public static final String DEFAULT_VERSION = "14.5.0";

    /**
     * Configuration file used by convention, relative to the base dir, when it exists.
     */
    public static final String CONVENTIONAL_CONFIG_FILE = "config/checkstyle/checkstyle.xml";

    /**
     * Configuration shipped with Checkstyle, used when no configuration file is found.
     */
    public static final String BUILT_IN_CONFIG = "/google_checks.xml";

    static final String XML_REPORT_NAME = "checkstyle-report.xml";

    static final String HTML_REPORT_NAME = "checkstyle-report.html";

    private static final String CHECKSTYLE_MODULE = "com.puppycrawl.tools:checkstyle";

    private static final String MAIN_CLASS = "com.puppycrawl.tools.checkstyle.Main";

    private final JkDependencyResolver dependencyResolver;

    private String version = DEFAULT_VERSION;

    private String config;

    private boolean failOnViolation = true;

    private int maxWarnings = 0;

    private boolean htmlReport = true;

    private JkCheckstyle(JkDependencyResolver dependencyResolver) {
        this.dependencyResolver = dependencyResolver;
    }

    /**
     * Creates a {@link JkCheckstyle} downloading Checkstyle with the specified resolver.
     */
    public static JkCheckstyle of(JkDependencyResolver dependencyResolver) {
        return new JkCheckstyle(dependencyResolver);
    }

    /**
     * Sets the Checkstyle version, resolved against 'com.puppycrawl.tools:checkstyle'.
     * A blank value means {@link #DEFAULT_VERSION}.
     */
    public JkCheckstyle setVersion(@JkDepSuggest(versionOnly = true, hint = CHECKSTYLE_MODULE + ":") String version) {
        this.version = JkUtilsString.isBlank(version) ? DEFAULT_VERSION : version.trim();
        return this;
    }

    /**
     * Sets the Checkstyle configuration: a file path, relative to the base dir passed to {@link #run}, or the name of
     * a configuration shipped with Checkstyle, such as '/google_checks.xml' or '/sun_checks.xml'.
     * A blank value means {@value #CONVENTIONAL_CONFIG_FILE} when it exists, {@value #BUILT_IN_CONFIG} otherwise.
     */
    public JkCheckstyle setConfig(String config) {
        this.config = JkUtilsString.isBlank(config) ? null : config.trim();
        return this;
    }

    /**
     * If <code>true</code> (the default), {@link #run} throws a {@link JkException} when Checkstyle reports an error,
     * or more warnings than {@link #setMaxWarnings(int)} allows. Otherwise, violations are only logged.
     */
    public JkCheckstyle setFailOnViolation(boolean failOnViolation) {
        this.failOnViolation = failOnViolation;
        return this;
    }

    /**
     * Sets the number of violations of severity 'warning' tolerated before failing. Default is 0.
     * Violations of severity 'error' are never tolerated, and those of severity 'info' are not counted.
     */
    public JkCheckstyle setMaxWarnings(int maxWarnings) {
        this.maxWarnings = maxWarnings;
        return this;
    }

    /**
     * If <code>true</code> (the default), an HTML report is written next to the XML one.
     */
    public JkCheckstyle setHtmlReport(boolean htmlReport) {
        this.htmlReport = htmlReport;
        return this;
    }

    /**
     * Checks the Java files of the specified sources, and writes the reports in the specified dir.
     *
     * @param baseDir   Dir to resolve a relative configuration path against, and to display file paths from.
     *                  The up-to-date checksum is stored in its '.jeka-work' dir.
     * @param sources   The sources to check: only their '.java' files are checked.
     * @param reportDir The dir where 'checkstyle-report.xml' and 'checkstyle-report.html' are written.
     * @return The numbers of errors and warnings found.
     * @throws JkException if Checkstyle can't run, or if the violations exceed the thresholds and
     *                     {@link #setFailOnViolation(boolean)} is <code>true</code>.
     */
    public Result run(Path baseDir, JkPathTreeSet sources, Path reportDir) {
        baseDir = baseDir.toAbsolutePath().normalize();
        reportDir = baseDir.resolve(reportDir).normalize();
        JkPathTreeSet javaSources = sources.andMatcher(JkPathMatcher.of("*.java", "**/*.java"));
        List<Path> files = javaSources.getFiles();
        Path xmlReport = reportDir.resolve(XML_REPORT_NAME);
        if (files.isEmpty()) {
            JkLog.info("No Java source file to check with Checkstyle.");
            return new Result(0, 0, null);
        }
        Path configFile = configFile(baseDir);
        String configArg = configFile != null ? configFile.toString() : effectiveConfigName();
        String configLabel = configFile != null && configFile.startsWith(baseDir)
                ? baseDir.relativize(configFile).toString() : configArg;

        // Work files are named after the report dir: checks of other sources in the same base dir don't share them
        Path workFilePrefix = baseDir.resolve(".jeka-work/checkstyle")
                .resolve(Integer.toHexString(reportDir.toString().hashCode()));
        JkPathFile stamp = JkPathFile.of(workFilePrefix + ".checksum");
        String checksum = checksum(baseDir, javaSources, configFile, configArg);
        boolean upToDate = stamp.exists() && checksum.equals(stamp.readAsString()) && Files.exists(xmlReport);
        if (upToDate) {
            JkLog.verbose("Sources, configuration and version unchanged: reuse Checkstyle report %s.", xmlReport);
        } else {
            stamp.deleteIfExist();   // no stamp left if the run fails
            launch(baseDir, workFilePrefix, files, configFile, configArg, configLabel, xmlReport);
            createParentDirs(stamp.get());
            stamp.write(checksum);
        }
        List<Violation> violations = Violation.parse(xmlReport);
        if (htmlReport) {
            Path htmlFile = reportDir.resolve(HTML_REPORT_NAME);
            if (!upToDate || !Files.exists(htmlFile)) {
                write(htmlFile, Violation.toHtml(violations, baseDir, version, configLabel));
            }
        }
        return evaluate(violations, baseDir, xmlReport, configLabel);
    }

    private Result evaluate(List<Violation> violations, Path baseDir, Path xmlReport, String configLabel) {
        int errors = 0;
        int warnings = 0;
        for (Violation violation : violations) {
            if (violation.isError()) {
                errors++;
            } else if (violation.isWarning()) {
                warnings++;
            }
            JkLog.info(violation.toLine(baseDir));
        }
        Result result = new Result(errors, warnings, xmlReport);
        String summary = String.format("Checkstyle %s with %s: %s error(s), %s warning(s) (max allowed: %s). Report: %s",
                version, configLabel, errors, warnings, maxWarnings, displayPath(baseDir, xmlReport));
        if (result.exceeds(maxWarnings)) {
            if (failOnViolation) {
                throw new JkException(summary);
            }
            JkLog.warn(summary);
        } else {
            JkLog.info(summary);
        }
        return result;
    }

    private void launch(Path baseDir, Path workFilePrefix, List<Path> files, Path configFile, String configArg,
                        String configLabel, Path xmlReport) {
        List<Path> classpath = dependencyResolver.resolveFiles(CHECKSTYLE_MODULE + ":" + version);
        Path argFile = Path.of(workFilePrefix + "-files.txt");
        StringBuilder fileList = new StringBuilder();
        files.forEach(file -> fileList.append(quote(file.toAbsolutePath().toString())).append('\n'));
        write(argFile, fileList.toString());
        JkJavaProcess process = JkJavaProcess.ofJava(MAIN_CLASS)
                .setClasspath(classpath)
                .setWorkingDir(baseDir)
                .addParams("-c", configArg, "-f", "xml", "-o", xmlReport.toString())
                .setFailOnError(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .setLogWithJekaDecorator(JkLog.isVerbose())   // the violations are logged from the report
                .setLogCommand(JkLog.isVerbose());
        if (configFile != null) {

            // As Gradle does, '${config_loc}' is the dir of the configuration file, to refer to suppression files.
            Path propertyFile = Path.of(workFilePrefix + ".properties");
            write(propertyFile, "config_loc=" + configFile.getParent().toString().replace("\\", "\\\\") + "\n");
            process.addParams("-p", propertyFile.toString());
        }
        process.addParams("@" + argFile);
        createParentDirs(xmlReport);
        try {
            Files.deleteIfExists(xmlReport);   // a report left by a previous run is not a result of this one
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        JkLog.info("Run Checkstyle %s with %s on %s file(s).", version, configLabel, files.size());
        JkProcResult procResult = process.exec();

        // Checkstyle exits with the number of errors found (modulo 256 on Unix), or with a negative code when it
        // can't run (e.g. a file it can't parse). The report is complete only when the run completes.
        int exitCode = procResult.getExitCode();
        boolean completed = Files.exists(xmlReport) && isCompleteReport(xmlReport);
        int errors = completed ? Violation.countErrors(Violation.parse(xmlReport)) : -1;
        if (!completed || (exitCode != errors && exitCode != (errors & 0xFF))) {
            throw new JkException("Checkstyle failed with exit code %s:%n%s%s",
                    procResult.getExitCode(), procResult.getStdoutAsString(), procResult.getStderrAsString());
        }
    }

    private Path configFile(Path baseDir) {
        if (config == null) {
            Path conventional = baseDir.resolve(CONVENTIONAL_CONFIG_FILE);
            return Files.isRegularFile(conventional) ? conventional : null;
        }
        Path candidate = baseDir.resolve(config).normalize();
        if (Files.isRegularFile(candidate)) {
            return candidate;
        }
        return null;   // Checkstyle resolves it as a resource, or fails
    }

    private String effectiveConfigName() {
        return config == null ? BUILT_IN_CONFIG : config;
    }

    private String checksum(Path baseDir, JkPathTreeSet javaSources, Path configFile, String configArg) {
        StringBuilder result = new StringBuilder();
        result.append(javaSources.checksum("SHA-256")).append('|').append(version).append('|').append(configArg);
        if (configFile != null) {
            result.append('|').append(JkPathFile.of(configFile).getChecksum("SHA-256"));

            // A config file in its own dir, as 'config/checkstyle', may refer to its siblings
            // (suppressions, headers) through '${config_loc}'. The base dir holds the outputs: not an input.
            Path configDir = configFile.getParent();
            if (!configDir.equals(baseDir)) {
                result.append('|').append(JkPathTree.of(configDir).checksum("SHA-256"));
            }
        }
        return result.toString();
    }

    private static String displayPath(Path baseDir, Path file) {
        return file.startsWith(baseDir) ? baseDir.relativize(file).toString() : file.toString();
    }

    private static boolean isCompleteReport(Path xmlReport) {
        try {
            return Files.readString(xmlReport).trim().endsWith("</checkstyle>");
        } catch (IOException e) {
            return false;
        }
    }

    private static String quote(String path) {
        return "\"" + path.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static void write(Path file, String content) {
        createParentDirs(file);
        try {
            Files.writeString(file, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void createParentDirs(Path file) {
        try {
            Files.createDirectories(file.getParent());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Numbers of violations found by a Checkstyle run.
     *
     * @param errors    Number of violations of severity 'error'.
     * @param warnings  Number of violations of severity 'warning'.
     * @param xmlReport The XML report, or <code>null</code> when there was no file to check.
     */
    public record Result(int errors, int warnings, Path xmlReport) {

        /**
         * Returns <code>true</code> if there is an error, or more warnings than the specified maximum.
         */
        public boolean exceeds(int maxWarnings) {
            return errors > 0 || warnings > maxWarnings;
        }
    }

    // A violation read from the Checkstyle XML report
    private record Violation(Path file, String line, String column, String severity, String message, String source) {

        boolean isError() {
            return "error".equals(severity);
        }

        boolean isWarning() {
            return "warning".equals(severity);
        }

        // As Checkstyle's plain format: [WARN] src/Foo.java:4:19: message [CheckName]
        String toLine(Path baseDir) {
            String label = isError() ? "ERROR" : isWarning() ? "WARN" : severity.toUpperCase();
            StringBuilder sb = new StringBuilder("[").append(label).append("] ").append(displayPath(baseDir));
            if (!line.isEmpty()) {
                sb.append(':').append(line);
            }
            if (!column.isEmpty()) {
                sb.append(':').append(column);
            }
            return sb.append(": ").append(message).append(" [").append(checkName()).append(']').toString();
        }

        String displayPath(Path baseDir) {
            Path absolute = file.toAbsolutePath().normalize();
            return absolute.startsWith(baseDir) ? baseDir.relativize(absolute).toString() : absolute.toString();
        }

        String checkName() {
            int hash = source.indexOf('#');
            if (hash >= 0) {
                return source.substring(hash + 1);
            }
            String simpleName = source.substring(source.lastIndexOf('.') + 1);
            return simpleName.endsWith("Check")
                    ? simpleName.substring(0, simpleName.length() - "Check".length()) : simpleName;
        }

        static int countErrors(List<Violation> violations) {
            return (int) violations.stream().filter(Violation::isError).count();
        }

        static List<Violation> parse(Path xmlReport) {
            Document document;
            try {
                DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
                factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                document = factory.newDocumentBuilder().parse(xmlReport.toFile());
            } catch (Exception e) {
                throw new JkException("Can't read the Checkstyle report %s: %s", xmlReport, e.getMessage());
            }
            List<Violation> result = new ArrayList<>();
            NodeList fileNodes = document.getDocumentElement().getElementsByTagName("file");
            for (int i = 0; i < fileNodes.getLength(); i++) {
                Element fileElement = (Element) fileNodes.item(i);
                Path file = Path.of(fileElement.getAttribute("name"));
                NodeList errorNodes = fileElement.getElementsByTagName("error");
                for (int j = 0; j < errorNodes.getLength(); j++) {
                    Element error = (Element) errorNodes.item(j);
                    result.add(new Violation(file, error.getAttribute("line"), error.getAttribute("column"),
                            error.getAttribute("severity"), error.getAttribute("message"),
                            error.getAttribute("source")));
                }
            }
            return result;
        }

        static String toHtml(List<Violation> violations, Path baseDir, String version, String config) {
            Map<String, List<Violation>> byFile = new TreeMap<>();
            violations.forEach(v -> byFile.computeIfAbsent(v.displayPath(baseDir), k -> new ArrayList<>()).add(v));
            StringBuilder sb = new StringBuilder();
            sb.append("<!DOCTYPE html>\n<html><head><meta charset=\"UTF-8\"><title>Checkstyle report</title>\n")
                    .append("<style>body{font-family:sans-serif}table{border-collapse:collapse}")
                    .append("td,th{border:1px solid #ccc;padding:2px 6px;text-align:left}")
                    .append(".error{color:#b00}.warning{color:#a60}</style></head><body>\n")
                    .append("<h1>Checkstyle report</h1>\n<p>Checkstyle ").append(escape(version))
                    .append(", configuration ").append(escape(config)).append(": ")
                    .append(countErrors(violations)).append(" error(s), ")
                    .append(violations.stream().filter(Violation::isWarning).count()).append(" warning(s), in ")
                    .append(byFile.size()).append(" file(s).</p>\n");
            byFile.forEach((file, fileViolations) -> {
                sb.append("<h2>").append(escape(file)).append("</h2>\n<table><tr><th>Severity</th><th>Line</th>")
                        .append("<th>Column</th><th>Message</th><th>Check</th></tr>\n");
                fileViolations.forEach(v -> sb.append("<tr class=\"").append(escape(v.severity)).append("\"><td>")
                        .append(escape(v.severity)).append("</td><td>").append(escape(v.line)).append("</td><td>")
                        .append(escape(v.column)).append("</td><td>").append(escape(v.message)).append("</td><td>")
                        .append(escape(v.checkName())).append("</td></tr>\n"));
                sb.append("</table>\n");
            });
            return sb.append("</body></html>\n").toString();
        }

        private static String escape(String text) {
            return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                    .replace("\"", "&quot;").replace("'", "&#39;");
        }
    }

}
