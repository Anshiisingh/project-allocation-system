"""Writes the synthetic cohort used by the demo and the evaluation.

Every person here is invented. Each student and supervisor carries a topic label that the
services never see: it exists only so the evaluation can check the result. "direct" interests use
the field's usual vocabulary; "paraphrased" ones describe the same field without its key terms.
"""

import json
from pathlib import Path

OUTPUT = Path(__file__).parent.parent / "core-service/src/main/resources/demo/cohort.json"

FACULTY = [
    ("medical-imaging", "Dr. Leela Varman", "Medical image analysis, deep learning for radiology, tumour segmentation", 2),
    ("language", "Dr. Omkar Desai", "Natural language processing, machine translation, low-resource Indian languages", 2),
    ("security", "Dr. Farida Contractor", "Network security, intrusion detection, malware analysis", 2),
    ("agriculture", "Dr. Bhaskar Gowda", "Precision agriculture, crop disease detection, soil sensing", 2),
    ("robotics", "Dr. Ishaan Kulkarni", "Robotics, motion planning, autonomous navigation", 2),
    ("blockchain", "Dr. Tara Fernandes", "Blockchain, smart contracts, decentralised applications", 2),
    ("recommenders", "Dr. Yusuf Merchant", "Recommender systems, user behaviour modelling, information retrieval", 2),
    ("traffic", "Dr. Revathi Subramaniam", "Intelligent transportation systems, vehicle detection, traffic flow prediction", 2),
    ("ar-vr", "Dr. Kunal Bhatt", "Augmented reality, virtual reality, human-computer interaction", 2),
    ("energy", "Dr. Nandita Sen", "Smart grids, load forecasting, renewable energy systems", 2),
    ("cloud", "Dr. Harpreet Gill", "Cloud computing, container orchestration, distributed systems", 2),
    ("finance", "Dr. Meher Irani", "Financial fraud detection, credit risk modelling, time series of stock prices", 2),
    ("language", "Dr. Savita Joglekar", "Speech recognition, conversational agents, text summarization", 1),
    ("security", "Dr. Aniket Rawat", "Cryptography, privacy-preserving computation, secure authentication", 1),
    ("cloud", "Dr. Pooja Lakhani", "Software engineering, DevOps, serverless architectures", 1),
]

# topic: three direct interests, then two paraphrased ones, each with skills
STUDENTS = {
    "medical-imaging": [
        ("Deep learning for medical image segmentation", ["Python", "PyTorch"]),
        ("Tumour detection in brain MRI scans using CNNs", ["Python", "OpenCV"]),
        ("Classifying chest X-ray images for radiology", ["TensorFlow", "Flask"]),
        ("Helping doctors spot pneumonia early from hospital scans", ["React", "SQL"]),
        ("Software that finds cancer in pictures taken inside the body", ["Java", "Docker"]),
    ],
    "language": [
        ("Machine translation between Indian languages", ["Python", "PyTorch"]),
        ("Natural language processing for Hindi and Tamil text", ["Python", "SQL"]),
        ("Text summarization and question answering with transformers", ["Python", "FastAPI"]),
        ("I want computers to understand what people write in Marathi", ["Java", "React"]),
        ("Making a bot my grandmother can talk to in her mother tongue", ["JavaScript", "Docker"]),
    ],
    "security": [
        ("Network intrusion detection with machine learning", ["Python", "Linux"]),
        ("Malware analysis and reverse engineering", ["C++", "Linux"]),
        ("Phishing website detection and web application security", ["JavaScript", "Python"]),
        ("Catching hackers before they break into a company", ["Java", "SQL"]),
        ("Stopping people from stealing passwords and login data", ["React", "Docker"]),
    ],
    "agriculture": [
        ("Crop disease detection from leaf images", ["Python", "TensorFlow"]),
        ("Soil moisture sensors for precision agriculture", ["C++", "Arduino"]),
        ("Crop yield prediction using weather data", ["Python", "SQL"]),
        ("Telling farmers when to water their fields", ["React", "Java"]),
        ("My family grows wheat and I want to help them lose less of it to pests", ["Flask", "Docker"]),
    ],
    "robotics": [
        ("Autonomous mobile robots and path planning", ["C++", "ROS"]),
        ("Robot arm control and motion planning", ["Python", "ROS"]),
        ("Drone navigation without GPS", ["C++", "OpenCV"]),
        ("A machine that carries boxes around a warehouse by itself", ["Java", "Arduino"]),
        ("Building something that can clean a room without bumping into furniture", ["Arduino", "SQL"]),
    ],
    "blockchain": [
        ("Smart contracts on Ethereum", ["Solidity", "JavaScript"]),
        ("Blockchain based supply chain tracking", ["Solidity", "Java"]),
        ("Decentralised applications and digital identity", ["React", "Solidity"]),
        ("College certificates nobody can forge, with no central office in charge", ["Python", "SQL"]),
        ("Voting records shared by everyone that no single person can change", ["Java", "Docker"]),
    ],
    "recommenders": [
        ("Recommender systems with collaborative filtering", ["Python", "SQL"]),
        ("Personalised product recommendation for e-commerce", ["Python", "React"]),
        ("User behaviour modelling and search ranking", ["Java", "SQL"]),
        ("Suggesting which film to watch next based on what you liked", ["JavaScript", "Flask"]),
        ("Showing shoppers things they will actually want to buy", ["Java", "Docker"]),
    ],
    "traffic": [
        ("Vehicle detection and counting from traffic cameras", ["Python", "OpenCV"]),
        ("Traffic flow prediction with graph neural networks", ["Python", "PyTorch"]),
        ("Number plate recognition for intelligent transportation", ["OpenCV", "Flask"]),
        ("Signals that change by how many cars are waiting", ["C++", "Arduino"]),
        ("Fewer jams on the road to my college every morning", ["React", "SQL"]),
    ],
    "ar-vr": [
        ("Virtual reality laboratory for physics education", ["Unity", "C#"]),
        ("Augmented reality app for interior design", ["Unity", "Java"]),
        ("Hand gesture interaction in mixed reality", ["C#", "Python"]),
        ("Walking around a historical monument while wearing a headset at home", ["Blender", "JavaScript"]),
        ("Pointing a phone at an engine and seeing labels float over its parts", ["Kotlin", "SQL"]),
    ],
    "energy": [
        ("Electricity load forecasting with LSTM networks", ["Python", "TensorFlow"]),
        ("Solar power output prediction for renewable energy", ["Python", "SQL"]),
        ("Smart grid monitoring and fault detection", ["Java", "Arduino"]),
        ("Cutting the power bill of our hostel", ["React", "Flask"]),
        ("Knowing a day ahead how much the panels on a roof will produce", ["C++", "Docker"]),
    ],
    "cloud": [
        ("Kubernetes autoscaling and container orchestration", ["Go", "Docker"]),
        ("Serverless computing and cost optimisation on AWS", ["Python", "AWS"]),
        ("Distributed systems and fault tolerant microservices", ["Java", "Docker"]),
        ("Keeping a website running when thousands of people open it at once", ["JavaScript", "Linux"]),
        ("Releasing new versions of an app many times a day without downtime", ["Python", "React"]),
    ],
    "finance": [
        ("Credit card fraud detection on imbalanced data", ["Python", "SQL"]),
        ("Stock price time series forecasting", ["Python", "TensorFlow"]),
        ("Credit risk scoring with explainable models", ["Python", "Flask"]),
        ("Warning a bank when a payment looks fake", ["Java", "Docker"]),
        ("Working out who will not pay back a loan", ["React", "SQL"]),
    ],
}

FIRST = "Aarohi Dev Mira Kabir Naina Rohan Saanvi Tejas Urvi Vihaan Zoya Arnav".split()
LAST = "Acharya Bose Chauhan Dutta Iyer".split()


def main() -> None:
    students = []
    for t, (topic, rows) in enumerate(STUDENTS.items()):
        for i, (interests, skills) in enumerate(rows):
            # Spread the names so that teammates do not share one: names must not hint at topics.
            name = f"{FIRST[(5 * t + i) % 12]} {LAST[(5 * t + i) % 5]}"
            students.append(
                {
                    "name": name,
                    "email": name.lower().replace(" ", ".") + "@students.example.edu",
                    "interests": interests,
                    "skills": skills,
                    "topic": topic,
                    "wording": "direct" if i < 3 else "paraphrased",
                }
            )
    assert len({s["name"] for s in students}) == len(students)
    # Interleave topics so that input order carries no information.
    students = [students[t * 5 + i] for i in range(5) for t in range(len(STUDENTS))]
    faculty = [
        {
            "name": name,
            "email": name.removeprefix("Dr. ").lower().replace(" ", ".") + "@faculty.example.edu",
            "department": "Computer Science and Engineering",
            "expertise": expertise,
            "capacity": capacity,
            "topic": topic,
        }
        for topic, name, expertise, capacity in FACULTY
    ]
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_text(json.dumps({"students": students, "faculty": faculty}, indent=2) + "\n")
    print(f"{len(students)} students, {len(faculty)} faculty -> {OUTPUT}")


if __name__ == "__main__":
    main()
