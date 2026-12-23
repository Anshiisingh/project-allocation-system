package dev.allocation.round;

import dev.allocation.people.Student;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.hibernate.annotations.BatchSize;

@Entity
public class Team {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "round_id")
    private AllocationRound round;
    private int number;
    private String keywords;
    private Double cohesion;
    private Double skillDiversity;
    private String topicTitle;
    private String topicAbstract;

    @OneToMany(mappedBy = "team", cascade = CascadeType.PERSIST)
    @BatchSize(size = 100)
    private List<TeamMember> members = new ArrayList<>();

    protected Team() {
    }

    Team(AllocationRound round, int number, List<String> keywords, double cohesion,
         double skillDiversity, List<Student> students) {
        this.round = round;
        this.number = number;
        this.keywords = String.join(", ", keywords);
        this.cohesion = cohesion;
        this.skillDiversity = skillDiversity;
        students.forEach(s -> members.add(new TeamMember(this, s)));
    }

    void setTopic(String title, String description) {
        this.topicTitle = title;
        this.topicAbstract = description;
    }

    /** The scores described the team the algorithm built, so a manual change makes them untrue. */
    void clearScores() {
        this.cohesion = null;
        this.skillDiversity = null;
    }

    /** What the team wants to work on: its topic if it has one, otherwise its members' interests. */
    String matchingText() {
        return topicTitle != null
                ? topicTitle + ". " + topicAbstract
                : members.stream().map(m -> m.getStudent().getInterests())
                        .collect(Collectors.joining("\n"));
    }

    public Long getId() {
        return id;
    }

    public AllocationRound getRound() {
        return round;
    }

    public int getNumber() {
        return number;
    }

    public String getKeywords() {
        return keywords;
    }

    public Double getCohesion() {
        return cohesion;
    }

    public Double getSkillDiversity() {
        return skillDiversity;
    }

    public String getTopicTitle() {
        return topicTitle;
    }

    public String getTopicAbstract() {
        return topicAbstract;
    }

    public List<TeamMember> getMembers() {
        return members;
    }
}
