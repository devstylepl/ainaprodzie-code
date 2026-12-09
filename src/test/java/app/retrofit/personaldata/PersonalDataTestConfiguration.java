package app.retrofit.personaldata;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;

/// Gives every regular test context the [StubPersonalDataMasker] in place of Presidio, for the chat and the knowledge
/// base alike. A plain `@Configuration` found by component scanning, so the package's test folder goes away together
/// with it. The evaluations run without the `test` profile and get Presidio.
@Configuration(proxyBeanMethods = false)
@Profile("test")
class PersonalDataTestConfiguration {

	@Bean
	@Primary
	StubPersonalDataMasker stubPersonalDataMasker() {
		return new StubPersonalDataMasker();
	}

}
