package com.spotify.aidj;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Smoke test for the application context. Uses the in-memory test profile so running the
 * suite never touches the developer's file-backed demo database.
 */
@SpringBootTest
@ActiveProfiles("test")
class AiDjStudioApplicationTests {

	@Test
	void contextLoads() {
	}
}
