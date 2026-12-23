package dev.allocation.demo;

import dev.allocation.account.AccountService;
import dev.allocation.people.Faculty;
import dev.allocation.people.FacultyRepository;
import dev.allocation.people.Student;
import dev.allocation.people.StudentRepository;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Loads the invented cohort into an empty database. Never enable this profile for real use. */
@Component
@Profile("demo")
class DemoData implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoData.class);
    private static final String PASSWORD = "demo-password";

    record Cohort(List<Person> students, List<Person> faculty) {
    }

    /** "topic" and "wording" in the file are evaluation labels, and are left out on purpose. */
    record Person(String name, String email, String interests, List<String> skills,
                  String department, String expertise, Integer capacity) {
    }

    private final StudentRepository students;
    private final FacultyRepository faculty;
    private final AccountService accounts;
    private final JsonMapper json;
    private final Resource file;

    DemoData(StudentRepository students, FacultyRepository faculty, AccountService accounts,
             JsonMapper json, @Value("classpath:demo/cohort.json") Resource file) {
        this.students = students;
        this.faculty = faculty;
        this.accounts = accounts;
        this.json = json;
        this.file = file;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws IOException {
        if (students.count() > 0 || faculty.count() > 0) {
            return;
        }
        Cohort cohort;
        try (InputStream in = file.getInputStream()) {
            cohort = json.readValue(in, Cohort.class);
        }
        for (Person p : cohort.students()) {
            accounts.createFor(students.save(
                    new Student(p.name(), p.email(), p.interests(), p.skills())), PASSWORD);
        }
        for (Person p : cohort.faculty()) {
            accounts.createFor(faculty.save(new Faculty(p.name(), p.email(), p.department(),
                    p.expertise(), p.capacity())), PASSWORD);
        }
        accounts.createCoordinatorIfMissing("coordinator@example.edu", PASSWORD);
        log.warn("Demo data loaded. Every demo account uses the same public password.");
    }
}
