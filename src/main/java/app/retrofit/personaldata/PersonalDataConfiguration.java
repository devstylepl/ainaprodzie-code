package app.retrofit.personaldata;

import java.net.URI;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;

import tools.jackson.databind.json.JsonMapper;

/// The one Presidio client, the [PersonalDataMasker], and its `retrofit.presidio` keys.
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PersonalDataConfiguration.PresidioProperties.class)
class PersonalDataConfiguration {

	/// Where Presidio's analyzer and anonymizer answer.
	@ConfigurationProperties("retrofit.presidio")
	record PresidioProperties(URI analyzerUrl, URI anonymizerUrl) {
	}

	@Bean
	PresidioMasker presidioMasker(PresidioProperties properties,
			@Value("classpath:presidio/requests.yaml") Resource requests, JsonMapper json) {
		return new PresidioMasker(properties.analyzerUrl(), properties.anonymizerUrl(), PresidioRequests.read(requests),
				json);
	}

}
