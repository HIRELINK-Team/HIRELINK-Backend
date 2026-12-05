package com.hirelink.domain.jobposting;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class JobPostingDefaultImageMigrationIntegrationTest {

	@Container
	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

	@Test
	void assignsEveryExistingPostingOnceAndEnforcesTheSupportedRange() {
		var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
		Flyway.configure().dataSource(source).target("50").load().migrate();
		var jdbc = new JdbcTemplate(source);
		jdbc.update("insert into user_account(id,email,role,name) values (1,'employer@example.com','EMPLOYER','사업주')");
		long workplace = jdbc.queryForObject("""
				insert into workplace(employer_user_id, workplace_name, representative_name,
				business_registration_file_key, business_registration_number, business_type_id,
				workplace_address, latitude, longitude, employee_count_range)
				values (1, '테스트 사업장', '테스트 대표자', 'test-documents/certificate.pdf', '1234567890', 1,
				        '테스트 주소', 37.1234567, 126.1234567, 'UNDER_5') returning id
				""", Long.class);
		jdbc.update("insert into job_posting(id,workplace_id,status) values (1,?,'DRAFT'), (2,?,'RECRUITING')",
				workplace, workplace);

		var flyway = Flyway.configure().dataSource(source).target("51").load();
		assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
		flyway.validate();

		var assigned = jdbc.queryForList("select default_image_number from job_posting order by id", Integer.class);
		assertThat(assigned).hasSize(2).allMatch(number -> number >= 1 && number <= 20);
		assertThat(flyway.migrate().migrationsExecuted).isZero();
		assertThat(jdbc.queryForList("select default_image_number from job_posting order by id", Integer.class))
				.isEqualTo(assigned);
		jdbc.update("insert into job_posting(id,workplace_id,status) values (3,?,'DRAFT')", workplace);
		assertThat(jdbc.queryForObject("select default_image_number from job_posting where id = 3", Integer.class))
				.isBetween(1, 20);
		assertThatThrownBy(() -> jdbc.update("update job_posting set default_image_number = 21 where id = 1"))
				.hasMessageContaining("ck_job_posting_default_image_number");
	}
}
