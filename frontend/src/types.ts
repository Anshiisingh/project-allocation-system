// The answers of core-service. Its records are the source of truth; see /swagger-ui.html.

export type Role = "COORDINATOR" | "FACULTY" | "STUDENT";
export interface Me { email: string; role: Role }

export type Status = "DRAFT" | "SELECTING" | "GROUPED" | "MATCHED" | "ACTIVE" | "CLOSED";

export interface Round {
  id: number;
  name: string;
  status: Status;
  teamSize: number;
  skillWeight: number;
  academicYear: string | null;
  semester: string | null;
  protectWeak: boolean;
  selectionDeadline: string | null;
  students: number;
}

export interface Member { id: number; name: string; interests: string; idea: string | null; skills: string[] }
export interface Candidate { facultyId: number; name: string; score: number; matchedArea: string }

export interface Supervision {
  id: number;
  facultyId: number;
  facultyName: string;
  status: "PROPOSED" | "ACCEPTED";
  /** This and what follows is only sent to coordinators. */
  source: "MATCHED" | "MANUAL" | "REQUESTED" | null;
  score: number | null;
  rank: number | null;
  matchedArea: string | null;
  candidates: Candidate[];
}

export interface Evaluation {
  id: number;
  facultyName: string;
  mine: boolean;
  mark: number | null;
  comment: string | null;
  matchedArea: string | null;
}

export interface Team {
  id: number;
  number: number;
  keywords: string[];
  cohesion: number | null;
  skillDiversity: number | null;
  topicTitle: string | null;
  topicAbstract: string | null;
  selfChosen: boolean;
  members: Member[];
  supervision: Supervision | null;
  refusals: { facultyName: string; reason: string }[];
  evaluations: Evaluation[];
}

export interface RoundDetail {
  round: Round;
  teams: Team[];
  events: { at: string; actor: string; action: string; detail: string }[];
}

export interface MatchOption { protectWeak: boolean; average: number; weakest: number; weakMatches: number; teams: number }
export interface Move {
  teamId: number;
  teamNumber: number;
  fromName: string | null;
  fromScore: number | null;
  toFacultyId: number;
  toName: string;
  toScore: number;
  matchedArea: string | null;
}
export interface WhatIf { moves: Move[]; change: number }
export interface Bottlenecks {
  withoutPlace: number;
  bottlenecks: { facultyId: number; name: string; capacity: number; placed: number; gain: number; moves: Move[] }[];
}

export type Progress = "NOTHING_YET" | "IDEA" | "REQUESTED" | "IN_TEAM" | "SUPERVISOR_PROPOSED" | "ASSIGNED";
export interface Participant {
  studentId: number;
  name: string;
  email: string;
  ideaTitle: string | null;
  progress: Progress;
  facultyName: string | null;
}

export type RequestStatus = "PENDING" | "APPROVED" | "REJECTED" | "WITHDRAWN" | "EXPIRED";
export interface MySelection {
  title: string | null;
  description: string | null;
  requests: { id: number; facultyName: string; status: RequestStatus; reason: string | null; at: string }[];
}
export interface Recommendation {
  facultyId: number;
  name: string;
  department: string;
  expertise: string;
  score: number;
  matchedArea: string;
  freePlaces: number;
}
export interface IncomingRequest {
  id: number;
  roundName: string;
  studentName: string;
  studentEmail: string;
  skills: string[];
  title: string;
  description: string;
  at: string;
}

export interface Report {
  id: number;
  stage: "PROPOSAL" | "MIDTERM" | "FINAL";
  content: string;
  submittedAt: string;
  review: "PENDING" | "APPROVED" | "CHANGES_REQUESTED";
  reviewComment: string | null;
  summaryStatus: "PENDING" | "READY" | "FAILED";
  summary: string | null;
  summaryMethod: "abstractive" | "extractive" | null;
  summaryModel: string | null;
  summarySentences: { sentence: string; source: string; support: number; unsupportedNumbers: string }[];
  fileName: string | null;
}

export interface Student { id: number; name: string; email: string; interests: string; skills: string[] }
export interface Faculty {
  id: number;
  name: string;
  email: string;
  department: string;
  expertise: string;
  capacity: number;
  orcid: string | null;
  scopusId: string | null;
}

export interface Workload { facultyId: number; name: string; teams: number; capacity: number }
export interface Overview {
  students: number;
  faculty: number;
  teams: number;
  accepted: number;
  proposed: number;
  withoutSupervisor: number;
  pendingRequests: number;
  workload: Workload[];
}
export interface MyWork { teams: number; capacity: number; pendingRequests: number; completedProjects: number }
