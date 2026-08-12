package io.eventim.e2e;

import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.BeforeAll;

/** Fails once, with a useful message, rather than dozens of connection errors. */
abstract class EnvironmentUp {

    @BeforeAll
    static void requireDeployedStack() {
        if (!BookingApi.isUp()) {
            fail("""
                    The deployed stack is not answering.

                      ./scripts/setup.sh

                    Override the addresses with -Dbooking.url / -Dpayment.url.""");
        }
    }
}
