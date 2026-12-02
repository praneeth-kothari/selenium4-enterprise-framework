package base;

import com.enterprise.framework.api.CircuitBreaker;
import com.enterprise.framework.config.ConfigManager;
import com.enterprise.framework.driver.DriverFactory;
import com.enterprise.framework.driver.DriverManager;
import com.enterprise.framework.listener.CircuitBreakerListener;
import com.enterprise.framework.listener.RetryTransformer;
import com.enterprise.framework.listener.SuiteListener;
import com.enterprise.framework.listener.TestListener;
import com.enterprise.framework.utils.WaitUtils;

import org.openqa.selenium.WebDriver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.SkipException;
import org.testng.annotations.Listeners;

import java.lang.reflect.Method;

/**
 * Base class for UI tests: one fresh, isolated driver per test method -
 * the only safe pattern for parallel execution.
 *
 * <p>The {@code @Listeners} annotation also registers the suite/test/retry
 * listeners for IDE runs (right-click -> Run As -> TestNG Test in Eclipse),
 * so single-class runs get the same retry, screenshots and Allure behavior
 * as suite-XML/Maven runs. TestNG deduplicates listeners, so registering
 * them here AND in testng.xml is safe - they execute only once.</p>
 */
@Listeners({SuiteListener.class, TestListener.class, CircuitBreakerListener.class, RetryTransformer.class})
public abstract class BaseUiTest {

    protected final Logger log = LoggerFactory.getLogger(getClass());

    @BeforeMethod(alwaysRun = true)
    public void startDriver(Method method) {
        // Never spawn a browser on a dead environment
        if (CircuitBreaker.isOpen()) {
            throw new SkipException(CircuitBreaker.getTripReason());
        }
        WebDriver driver = DriverFactory.createDriver();
        DriverManager.setDriver(driver);
        driver.get(ConfigManager.baseUrlUi());
        WaitUtils.waitForPageReady();
        log.info("Opened {} for {}", ConfigManager.baseUrlUi(), method.getName());
    }

    @AfterMethod(alwaysRun = true)
    public void stopDriver() {
        DriverManager.unload();
    }
}
