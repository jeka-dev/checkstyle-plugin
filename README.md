<img src="https://raw.githubusercontent.com/jeka-dev/jeka/master/docs/images/plugins/checkstyle.png" alt="Checkstyle + JeKa" width="360">

# Checkstyle Plugin for JeKa

[![Build](https://img.shields.io/github/actions/workflow/status/jeka-dev/checkstyle-plugin/main.yml?branch=master)](https://github.com/jeka-dev/checkstyle-plugin/actions/workflows/main.yml)
[![Maven Central](https://img.shields.io/badge/dynamic/xml?url=https%3A%2F%2Frepo1.maven.org%2Fmaven2%2Fdev%2Fjeka%2Fcheckstyle-plugin%2Fmaven-metadata.xml&query=%2F%2Frelease&label=maven-central&color=orange)](https://central.sonatype.com/artifact/dev.jeka/checkstyle-plugin)
[![JeKa](https://img.shields.io/badge/JeKa-0.12.0-blue)](https://jeka.dev)
[![License](https://img.shields.io/github/license/jeka-dev/checkstyle-plugin)](LICENSE)

Run [Checkstyle](https://checkstyle.org) on JeKa projects.

The `checkstyle` KBean checks the main Java sources of a `project` (or the code of `jeka-src`, without project), prints the violations, writes XML
and HTML reports, and fails the build when there are too many violations.

*This plugin requires JeKa 0.12.0 or greater. Tested with JeKa 0.12.0.*

## Initialization

**Optional.** Its own methods work without it. Initialize the plugin to run it as part of the project build. Either:

- add `@checkstyle=on` to *jeka.properties*, to [initialize it](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized) on every run of `jeka`;
- or name it on the command line, to initialize it for that run only: `jeka project: build checkstyle:`.

| Command | Without initialization | With initialization |
|---|---|---|
| `jeka checkstyle: check` | Runs Checkstyle. | Same. |
| `jeka project: checkQuality` | Doesn't run Checkstyle. | Runs Checkstyle. |
| `jeka project: build` | Doesn't run Checkstyle. | Runs Checkstyle, after the tests and the packaging. |

## Configuration

Add the plugin and initialize it in the *jeka.properties* file of your project:

```properties
jeka.classpath=dev.jeka:checkstyle-plugin:0.12.0-0
@checkstyle=on
```

`@checkstyle=on` is optional: see [Initialization](#initialization).

Then:

- `jeka project: build` cleans, compiles, tests, packs, then runs the quality checks, now including Checkstyle;
- `jeka project: checkQuality` runs the quality checks only;
- `jeka checkstyle: check` runs Checkstyle only. It needs no `@checkstyle=on`.

Checkstyle is downloaded from Maven Central (or from your `jeka.repos.download` repositories) on first use, then cached.

Example of output, with the default configuration:

```text
Run Checkstyle 14.5.0 with /google_checks.xml on 1 file(s).
[WARN] src/main/java/app/Hello.java:9:9: 'if' construct must use '{}'s. [NeedBraces]
ERROR: Checkstyle 14.5.0 with /google_checks.xml: 0 error(s), 1 warning(s) (max allowed: 0). Report: jeka-output/checkstyle/checkstyle-report.xml
```

### Configuration file

Checkstyle uses, in this order:

1. the file set in `@checkstyle.configFile`, relative to the base dir;
2. `config/checkstyle/checkstyle.xml`, if it exists, as with Gradle;
3. `/google_checks.xml`, the [Google Java Style](https://checkstyle.org/google_style.html) configuration shipped
   with Checkstyle. It reports violations with severity `warning`.

`@checkstyle.configFile` also accepts the configurations shipped with Checkstyle: `/google_checks.xml` and
`/sun_checks.xml` (the [Sun conventions](https://checkstyle.org/sun_style.html), much stricter, severity `error`).

In the configuration file, `${config_loc}` is the directory of the file, as with Gradle, to refer to a suppression file:

```xml
<module name="SuppressionFilter">
    <property name="file" value="${config_loc}/suppressions.xml"/>
</module>
```

### Failing the build

By default, the check fails on any violation of severity `error` or `warning`. Violations of severity `info` are
printed, not counted.

```properties
# Tolerate up to 20 warnings. Errors are never tolerated.
@checkstyle.maxWarnings=20

# Print violations, but never fail
@checkstyle.failOnViolation=false
```

Gradle users: `maxWarnings` defaults to 0 here, not to unlimited as with Gradle, because the default configuration
reports warnings only.

## Properties

| Property | Default | Description |
|---|---|---|
| `@checkstyle.checkstyleVersion` | `14.5.0` | Checkstyle version, resolved against `com.puppycrawl.tools:checkstyle`. Checkstyle 11+ needs Java 17+, 13+ Java 21+. |
| `@checkstyle.configFile` | see above | File path relative to the base dir, or `/google_checks.xml` or `/sun_checks.xml`. |
| `@checkstyle.failOnViolation` | `true` | If `false`, violations are only printed. |
| `@checkstyle.maxWarnings` | `0` | Number of warnings tolerated before failing. |
| `@checkstyle.htmlReport` | `true` | Also writes an HTML report. |

With version `0.12.0-0` or older, `checkstyleVersion` is named `version`.

Properties can also be passed on the command line: `jeka checkstyle: check failOnViolation=false`.

Run `jeka checkstyle: --doc` for the KBean documentation.

## Commands

| Command | Description |
|---|---|
| `checkstyle: check` | Checks the main Java sources of the project, or the code of `jeka-src` when there is no project. |

## What Is Checked

- **project** (`@project=on`, or a `src` dir): the main Java sources (`src/main/java` by default). Generated sources and
  test sources are not checked. The check is added to the project quality checks, run by `project: build` and
  `project: checkQuality`.
- **base** (`@jekasrc=on`): the Java files of `jeka-src`, except those in dirs starting with `_` (as `_dev`), which are
  not part of the application. A base has no quality-check phase: run `jeka checkstyle: check`.

## Reports

Reports are written in `jeka-output/checkstyle`: `checkstyle-report.xml` (the Checkstyle XML format, read by CI
tools and SonarQube) and `checkstyle-report.html`.

## Up-to-Date Check

Checkstyle doesn't run again when the checked sources, the configuration file (and the other files of its directory,
unless it is the base dir) and the Checkstyle version are unchanged since the last run: the previous report is
evaluated again, with the current `failOnViolation` and `maxWarnings`. The checksum is stored in
`.jeka-work/checkstyle`.

## How It Runs

Checkstyle runs in a separate JVM, with the Java running JeKa, so that its libraries (Guava, ANTLR, Saxon...) can't
conflict with those of your build. The files to check are passed in an argument file, so the command line stays
short on large projects.

## Programmatic Usage

`JkCheckstyle` runs Checkstyle on any sources. For example, to also check the test sources, with the Sun conventions,
without failing the build:

```java
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.plugins.checkstyle.JkCheckstyle;

class Build extends KBean {

    @JkPostInit
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.qualityCheck.add("checkstyle-test", () -> JkCheckstyle.of(project.dependencyResolver)
                .setConfig("/sun_checks.xml")
                .setFailOnViolation(false)
                .run(project.getBaseDir(), project.test.compilation.layout.resolveSources(),
                        project.getOutputDir().resolve("checkstyle-test")));
    }
}
```

## Examples

- [samples/project-passing](samples/project-passing): a project with its own `config/checkstyle/checkstyle.xml` and a
  suppression file. `jeka project: build` passes.
- [samples/base-failing](samples/base-failing): a base with the default configuration. `jeka checkstyle: check` fails
  with 11 warnings; `jeka checkstyle: check failOnViolation=false` only prints them.

The samples use the plugin classes of this repo: build them first with `./jeka jekasrc: pack` at the repo root. From a
sample dir, run `jeka project: build`.

## Build this Repo

```shell
./jeka jekasrc: test pack
```

Tests downloading Checkstyle run only with the environment variable `JEKA_RUN_SLOW_TEST=true`, as on CI.
