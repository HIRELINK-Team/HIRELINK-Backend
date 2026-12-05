package com.hirelink.domain.student;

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
class StudentDefaultProfileImageMigrationIntegrationTest {

	@Container
	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

	@Test
	void assignsEveryExistingProfileOnceAndEnforcesTheSupportedRange() {
		var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
		Flyway.configure().dataSource(source).target("48").load().migrate();
		var jdbc = new JdbcTemplate(source);
		jdbc.update("insert into user_account(id,email,role,name) values (1,'first@example.com','STUDENT','첫째')");
		jdbc.update("insert into user_account(id,email,role,name) values (2,'second@example.com','STUDENT','둘째')");
		jdbc.update("""
				insert into student_profile(id,birth_date,nationality,current_region,korean_level)
				values (1,'2000-01-01','VN','서울','BEGINNER'), (2,'2001-01-01','MN','부산','ADVANCED')
				""");

		var flyway = Flyway.configure().dataSource(source).target("49").load();
		assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
		flyway.validate();

		var assigned = jdbc.queryForList("select profile_image_number from student_profile order by id", Integer.class);
		assertThat(assigned).hasSize(2).allMatch(number -> number >= 1 && number <= 37);
		assertThat(flyway.migrate().migrationsExecuted).isZero();
		assertThat(jdbc.queryForList("select profile_image_number from student_profile order by id", Integer.class))
				.isEqualTo(assigned);
		assertThatThrownBy(() -> jdbc.update("update student_profile set profile_image_number = 0 where id = 1"))
				.hasMessageContaining("ck_student_profile_image_number");
	}
}
