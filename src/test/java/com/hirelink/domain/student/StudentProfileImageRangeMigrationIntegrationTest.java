package com.hirelink.domain.student;

import java.util.Map;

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
class StudentProfileImageRangeMigrationIntegrationTest {

	@Container
	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

	@Test
	void preservesSupportedNumbersAndReassignsOnlyNumbersAboveTwenty() {
		var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
		Flyway.configure().dataSource(source).target("49").load().migrate();
		var jdbc = new JdbcTemplate(source);
		for (long id = 1; id <= 4; id++) {
			jdbc.update("insert into user_account(id,email,role,name) values (?,?,'STUDENT',?)",
					id, "student" + id + "@example.com", "학생" + id);
		}
		jdbc.update("""
				insert into student_profile(id,birth_date,nationality,current_region,korean_level,profile_image_number)
				values (1,'2000-01-01','VN','서울','BEGINNER',1),
				       (2,'2000-01-01','VN','서울','BEGINNER',20),
				       (3,'2000-01-01','VN','서울','BEGINNER',21),
				       (4,'2000-01-01','VN','서울','BEGINNER',37)
				""");

		var flyway = Flyway.configure().dataSource(source).target("50").load();
		assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
		flyway.validate();

		Map<Long, Integer> assigned = jdbc.query("select id, profile_image_number from student_profile order by id",
				result -> {
					var values = new java.util.LinkedHashMap<Long, Integer>();
					while (result.next()) {
						values.put(result.getLong("id"), result.getInt("profile_image_number"));
					}
					return values;
				});
		assertThat(assigned.get(1L)).isEqualTo(1);
		assertThat(assigned.get(2L)).isEqualTo(20);
		assertThat(assigned.get(3L)).isBetween(1, 20);
		assertThat(assigned.get(4L)).isBetween(1, 20);
		jdbc.update("insert into user_account(id,email,role,name) values (5,'student5@example.com','STUDENT','학생5')");
		jdbc.update("""
				insert into student_profile(id,birth_date,nationality,current_region,korean_level)
				values (5,'2000-01-01','VN','서울','BEGINNER')
				""");
		assertThat(jdbc.queryForObject("select profile_image_number from student_profile where id = 5", Integer.class))
				.isBetween(1, 20);
		assertThat(flyway.migrate().migrationsExecuted).isZero();
		assertThatThrownBy(() -> jdbc.update("update student_profile set profile_image_number = 21 where id = 1"))
				.hasMessageContaining("ck_student_profile_image_number");
	}
}
