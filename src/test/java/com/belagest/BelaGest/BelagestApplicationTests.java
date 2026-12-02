package com.belagest.BelaGest;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import com.belagest.BelaGest.support.PostgresTestConfig;

@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestConfig.class)
class BelagestApplicationTests {

	@Test
	void contextLoads() {
	}

}
