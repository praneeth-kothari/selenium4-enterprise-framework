package com.enterprise.framework.listener;

import com.enterprise.framework.config.ConfigManager;
import com.enterprise.framework.driver.DriverManager;
import com.enterprise.framework.report.AllureManager;
import com.enterprise.framework.utils.ScreenshotUtils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testng.ITestContext;
import org.testng.ITestListener;
import org.testng.ITestResult;

/**
 * Per-test lifecycle listener: captures screenshot + page source on failure,
 * attaches them to the Allure report and logs thread-aware progress lines
 * that make parallel runs easy to follow in CI consoles.
 */
public class TestListener implements ITestListener {

    private static final Logger LOG = LoggerFactory.getLogger(TestListener.class);

    @Override
    public void onTestStart(ITestResult result) {
        LOG.info("[{}] START  {}#{}", Thread.currentThread().getName(),
                result.getTestClass().getName(), result.getName());
    }

    @Override
    public void onTestSuccess(ITestResult result) {
        LOG.info("[{}] PASSED  {}#{} ({} ms)", Thread.currentThread().getName(),
                result.getTestClass().getName(), result.getName(), result.getEndMillis() - result.getStartMillis());
    }

    @Override
    public void onTestFailure(ITestResult result) {
        LOG.error("[{}] FAILED  {}#{} - {}", Thread.currentThread().getName(),
                result.getTestClass().getName(), result.getName(),
                result.getThrowable() == null ? "unknown" : result.getThrowable().getMessage());
        if (ConfigManager.screenshotOnFailure() && DriverManager.hasDriver()) {
            byte[] png = ScreenshotUtils.takeScreenshotAsBytes();
            AllureManager.attachScreenshot("failure-screenshot", png);
            AllureManager.attachText("page-source", ScreenshotUtils.pageSource());
            ScreenshotUtils.saveScreenshot(result.getName());
        }
    }

    @Override
    public void onTestSkipped(ITestResult result) {
        LOG.warn("[{}] SKIPPED {}#{}", Thread.currentThread().getName(),
                result.getTestClass().getName(), result.getName());
    }

    @Override
    public void onFinish(ITestContext context) {
        LOG.info("SUITE FINISHED '{}' - passed={} failed={} skipped={} total={}",
                context.getSuite().getName(),
                context.getPassedTests().size(),
                context.getFailedTests().size(),
                context.getSkippedTests().size(),
                context.getAllTestMethods().length);
    }
}
