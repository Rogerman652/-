package com.rogerproject.fishminer.demo;

import java.io.PrintWriter;
import org.junit.platform.engine.discovery.ClassNameFilter;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.TagFilter;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

/** Run unit tests only. Actual PostgreSQL integration checks belong to the isolated test project. */
public final class UnitTestLauncher {
    private UnitTestLauncher() {}

    public static void main(String[] args) {
        var tests = LauncherDiscoveryRequestBuilder.request()
                .selectors(DiscoverySelectors.selectPackage("com.rogerproject.fishminer"))
                .filters(ClassNameFilter.includeClassNamePatterns(".*Tests?$"), TagFilter.excludeTags("integration"))
                .build();
        var listener = new SummaryGeneratingListener();
        LauncherFactory.create().execute(tests, listener);
        var report = listener.getSummary();
        var out = new PrintWriter(System.out, true);
        report.printTo(out);
        report.printFailuresTo(out);
        if (report.getTestsFoundCount() == 0 || report.getTestsFailedCount() != 0
                || report.getContainersFailedCount() != 0 || report.getTestsAbortedCount() != 0) {
            System.exit(1);
        }
    }
}
