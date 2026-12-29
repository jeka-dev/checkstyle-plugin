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

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.tool.JkConstants;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDocUrl;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

@JkDoc("""
        Checks Java coding style with Checkstyle.

        Checks the main Java sources of the 'project' KBean, or the code of 'jeka-src' (KBean 'jekasrc') when there is no project.
        For a project, the check is added to its quality checks, run by 'project: build' and 'project: checkQuality'.
        Checkstyle is downloaded on first use. Reports are written in 'jeka-output/checkstyle'.""")
@JkDocUrl("https://github.com/jeka-dev/checkstyle-plugin")
public class CheckstyleKBean extends KBean {

    @JkDoc("Version of Checkstyle to run, resolved against 'com.puppycrawl.tools:checkstyle'.")
    @JkDepSuggest(versionOnly = true, hint = "com.puppycrawl.tools:checkstyle:")
    public String checkstyleVersion = JkCheckstyle.DEFAULT_VERSION;

    @JkDoc("Checkstyle configuration: a file path relative to the base dir, or a configuration shipped with " +
            "Checkstyle ('/google_checks.xml' or '/sun_checks.xml'). " +
            "If empty: 'config/checkstyle/checkstyle.xml' when it exists, '/google_checks.xml' otherwise.")
    public String configFile;

    @JkDoc("If true, the check fails when Checkstyle reports an error, or more warnings than 'maxWarnings'. " +
            "If false, violations are only logged.")
    public boolean failOnViolation = true;

    @JkDoc("Number of violations of severity 'warning' tolerated before failing. " +
            "Violations of severity 'error' are never tolerated.")
    public int maxWarnings = 0;

    @JkDoc("If true, an HTML report is written next to the XML one.")
    public boolean htmlReport = true;

    @JkDoc("Checks the main Java sources of the project, or the code of jeka-src when there is no project.")
    public void check() {
        if (getRunbase().getBuildableKBeanClass() == ProjectKBean.class) {
            check(load(ProjectKBean.class).project);
        } else {
            JekasrcKBean jekasrcKBean = load(JekasrcKBean.class);
            checkstyle().run(getBaseDir(), JkPathTreeSet.of(jekasrcKBean.getAppSources()),
                    getBaseDir().resolve(JkLocator.OUTPUT_PATH).resolve("checkstyle"));
        }
    }

    @JkDoc("Adds the Checkstyle check to the quality checks of the project.")
    @JkPostInit
    private void postInit(ProjectKBean projectKBean) {
        JkProject project = projectKBean.project;
        project.qualityCheck.add("checkstyle", () -> check(project));
    }

    private void check(JkProject project) {
        checkstyle().run(project.getBaseDir(), project.compilation.layout.resolveSources(),
                project.getOutputDir().resolve("checkstyle"));
    }

    private JkCheckstyle checkstyle() {
        return JkCheckstyle.of(getRunbase().getDependencyResolver())
                .setVersion(checkstyleVersion)
                .setConfig(configFile)
                .setFailOnViolation(failOnViolation)
                .setMaxWarnings(maxWarnings)
                .setHtmlReport(htmlReport);
    }

}
