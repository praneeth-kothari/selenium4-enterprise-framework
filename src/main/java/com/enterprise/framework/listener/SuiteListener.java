package com.enterprise.framework.listener;

import com.enterprise.framework.api.ApiFaultTolerance;
import com.enterprise.framework.config.ConfigManager;
import com.enterprise.framework.report.AllureManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testng.ISuite;
import org.testng.ISuiteListener;

/**
 * Suite-level listener: emits the runtime banner and seeds the Allure report
 * with environment metadata once per suite.
 */
public class SuiteListener implements ISuiteListener {

    private static final Logger LOG = LoggerFactory.getLogger(SuiteListener.class);

    @Override
    public void onStart(ISuite suite) {
        LOG.info("================================================================");
        LOG.info("Selenium 4 Enterprise Framework | suite: {} | env: {} | target: {} | browser: {} | headless: {}",
                suite.getName(), ConfigManager.env(), ConfigManager.target(),
                ConfigManager.browser(), ConfigManager.headless());
        LOG.info("================================================================");
        AllureManager.writeEnvironment();
        ApiFaultTolerance.resetHealth();
    }

    @Override
    public void onFinish(ISuite suite) {
        LOG.info("Suite '{}' completed. Allure results: mvn allure:serve", suite.getName());
    }
}
