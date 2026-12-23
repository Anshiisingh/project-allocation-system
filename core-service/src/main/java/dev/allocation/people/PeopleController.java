package dev.allocation.people;

import dev.allocation.account.AccountService;
import dev.allocation.nlp.Nlp;
import dev.allocation.nlp.NlpClient;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class PeopleController {

    record NewStudent(@NotBlank @Size(max = 200) String name, @NotBlank @Email String email,
                      @NotBlank @Size(max = 4000) String interests,
                      @NotNull @Size(max = 30) Set<@NotBlank @Size(max = 60) String> skills,
                      @NotNull @Size(min = 8, max = 72) String password) {
    }

    record NewFaculty(@NotBlank @Size(max = 200) String name, @NotBlank @Email String email,
                      @NotBlank @Size(max = 200) String department,
                      @NotBlank @Size(max = 4000) String expertise,
                      @Min(0) @Max(100) int capacity,
                      @NotNull @Size(min = 8, max = 72) String password) {
    }

    record StudentView(long id, String name, String email, String interests, List<String> skills) {
        static StudentView of(Student s) {
            return new StudentView(s.getId(), s.getName(), s.getEmail(), s.getInterests(),
                    s.getSkills().stream().sorted().toList());
        }
    }

    record FacultyView(long id, String name, String email, String department, String expertise,
                       int capacity) {
        static FacultyView of(Faculty f) {
            return new FacultyView(f.getId(), f.getName(), f.getEmail(), f.getDepartment(),
                    f.getExpertise(), f.getCapacity());
        }
    }

    private final StudentRepository students;
    private final FacultyRepository faculty;
    private final AccountService accounts;
    private final NlpClient nlp;

    PeopleController(StudentRepository students, FacultyRepository faculty, AccountService accounts,
                     NlpClient nlp) {
        this.students = students;
        this.faculty = faculty;
        this.accounts = accounts;
        this.nlp = nlp;
    }

    @PostMapping("/students")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public StudentView addStudent(@Valid @RequestBody NewStudent body) {
        Student student = students.save(
                new Student(body.name(), body.email(), body.interests(), body.skills()));
        accounts.createFor(student, body.password());
        return StudentView.of(student);
    }

    @GetMapping("/students")
    @Transactional(readOnly = true)
    public List<StudentView> listStudents() {
        return students.findAll(Sort.by("name")).stream().map(StudentView::of).toList();
    }

    @PostMapping("/faculty")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public FacultyView addFaculty(@Valid @RequestBody NewFaculty body) {
        Faculty member = faculty.save(new Faculty(body.name(), body.email(), body.department(),
                body.expertise(), body.capacity()));
        accounts.createFor(member, body.password());
        return FacultyView.of(member);
    }

    /** Only a suggestion: the coordinator edits it before saving anyone. */
    @GetMapping("/faculty/expertise")
    public Nlp.Expertise suggestExpertise(@RequestParam String orcid) {
        return nlp.expertise(orcid);
    }

    @GetMapping("/faculty")
    public List<FacultyView> listFaculty() {
        return faculty.findAll(Sort.by("name")).stream().map(FacultyView::of).toList();
    }
}
