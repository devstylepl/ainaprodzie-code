package app.retrofit.organization;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

import app.retrofit.RandomPortContext;
import app.retrofit.TestOrganizations;
import app.retrofit.TestUsers;
import app.retrofit.auth.Role;

/// The people the chat's directory reads (chat ADR 0009): those the caller may see, each by id and display name.
class OrganizationAccessPeopleTests extends RandomPortContext {

	@Autowired
	PasswordEncoder passwordEncoder;

	@Autowired
	OrganizationAccess access;

	@Autowired
	CallerLookup callers;

	TestUsers users;

	TestOrganizations organizations;

	String token;

	@BeforeEach
	void setUp() {
		users = new TestUsers(jdbc, passwordEncoder);
		organizations = new TestOrganizations(jdbc);
		token = HexFormat.of().toHexDigits(ThreadLocalRandom.current().nextInt());
	}

	@Test
	void aCustomerSeesTheUsersOfTheirOrganizationAndAllSupportStaff() {
		var organization = organizations.createOrganization("Acme-", 60);
		var customer = customerIn(organization, "Anna Acme " + token);
		customerIn(organization, "Adam Acme " + token);
		customerIn(organizations.createOrganization("Globex-", 60), "Greta Globex " + token);
		users.create(Role.SUPPORT, "Sam Support " + token);

		var people = access.peopleVisibleTo(callers.current(customer));

		assertThat(people).extracting(Person::name)
				.contains("Anna Acme " + token, "Adam Acme " + token, "Sam Support " + token)
				.doesNotContain("Greta Globex " + token);
	}

	@Test
	void supportStaffSeeEveryUser() {
		customerIn(organizations.createOrganization("Acme-", 60), "Anna Acme " + token);
		customerIn(organizations.createOrganization("Globex-", 60), "Greta Globex " + token);
		var support = users.create(Role.SUPPORT, "Sam Support " + token).id();
		users.create(Role.SUPPORT, "Ivy Support " + token);

		var people = access.peopleVisibleTo(callers.current(support));

		assertThat(people).extracting(Person::name).contains("Anna Acme " + token, "Greta Globex " + token,
				"Sam Support " + token, "Ivy Support " + token);
	}

	/// Old tickets name the people whose accounts are disabled since.
	@Test
	void disabledAccountsAreIncluded() {
		var organization = organizations.createOrganization("Acme-", 60);
		var customer = customerIn(organization, "Anna Acme " + token);
		var gone = customerIn(organization, "Adam Acme " + token);
		var goneSupport = users.create(Role.SUPPORT, "Sam Support " + token).id();
		users.disable(gone);
		users.disable(goneSupport);

		assertThat(access.peopleVisibleTo(callers.current(customer))).contains(
				new Person(gone, "Adam Acme " + token), new Person(goneSupport, "Sam Support " + token));
		assertThat(access.peopleVisibleTo(callers.current(users.create(Role.SUPPORT).id()))).contains(
				new Person(gone, "Adam Acme " + token), new Person(goneSupport, "Sam Support " + token));
	}

	/// The id tells two people of one name apart, so the chat can say that a name stands for no one person.
	@Test
	void twoPeopleOfOneNameAreListedEachWithTheirId() {
		var support = users.create(Role.SUPPORT).id();
		var anna = users.create(Role.USER, "Anna Acme " + token).id();
		var namesake = users.create(Role.USER, "Anna Acme " + token).id();

		assertThat(access.peopleVisibleTo(callers.current(support))).contains(
				new Person(anna, "Anna Acme " + token), new Person(namesake, "Anna Acme " + token));
	}

	private UUID customerIn(UUID organization, String displayName) {
		var customer = users.create(Role.USER, displayName);
		organizations.moveCustomer(customer.id(), organization);
		return customer.id();
	}

}
