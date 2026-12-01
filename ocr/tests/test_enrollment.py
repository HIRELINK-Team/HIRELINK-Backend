import unittest
from unittest.mock import patch

from fastapi.testclient import TestClient
from main import app
from enrollment import extract_enrollment, enrollment_reading_lines, enrollment_issuer_lines
from recognition import UnreadableDocument


class EnrollmentExtractionTest(unittest.TestCase):
    def extract(self, *lines):
        return extract_enrollment([["재학증명서", "학교명: 숭실대학교", *lines]])

    def test_explicit_year_wins_over_semesters(self):
        for year in range(1, 6):
            result = self.extract(f"{year}학년", "이수 학기 수: 9")
            self.assertEqual(result["gradeLevel"], year)
            self.assertIsNone(result["semesterCount"])

    def test_current_and_completed_semesters_are_not_incremented(self):
        for count in range(1, 10):
            for label in ("현재", "이수", "등록"):
                with self.subTest(count=count, label=label):
                    result = self.extract(f"{label} 학기 수: {count}")
                    self.assertEqual(result["semesterCount"], count)
                    self.assertIsNone(result["gradeLevel"])
            self.assertEqual(self.extract(f"제 {count} 학기 재학 중")["semesterCount"], count)

    def test_address_number_before_grade_label_is_not_a_grade(self):
        for grade in ("학년:3", "학 년 : 3", "학년 3", "학년:", "3학년"):
            with self.subTest(grade=grade):
                lines = ["주소: 예시시 예시로 1", grade]
                if grade == "학년:":
                    lines.append("3")
                self.assertEqual(self.extract(*lines)["gradeLevel"], 3)

    def test_calendar_semester_is_not_personal_semester_count(self):
        for calendar in ("2026학년도 2학기", "2026 학년도 제 2 학기", "학년도: 2026 2학기"):
            with self.subTest(calendar=calendar):
                with self.assertRaises(UnreadableDocument):
                    self.extract(calendar)
                result = self.extract(calendar, "이수 학기 수: 7")
                self.assertEqual(result["semesterCount"], 7)

    def test_campus_and_separate_field_value(self):
        result = extract_enrollment([["재 학 증 명 서", "학교명:", "숭실대학교", "캠퍼스: 서울", "학년: 3"]])
        self.assertEqual(result, {"universityName": "숭실대학교", "campusName": "서울", "gradeLevel": 3, "semesterCount": None})
        with self.assertRaises(UnreadableDocument):
            self.extract("2026학년도", "2학기")
        self.assertEqual(self.extract("2026학년도", "2학기", "이수 학기 수:", "5")["semesterCount"], 5)
        self.assertEqual(self.extract("3학년", "캠퍼스: 서울캠퍼스")["campusName"], "서울")

    def test_spaced_korean_issuer_and_repeated_school_are_one_candidate(self):
        result = extract_enrollment([["재 학 증 명 서", "학교명: 가상대학교", "학 년 : 4",
                                      "가 상 대 학 교 총 장"]])
        self.assertEqual(result, {"universityName": "가상대학교", "campusName": None,
                                  "gradeLevel": 4, "semesterCount": None})
        result = extract_enrollment([["재학증명서", "학교명:", "가 상 대 학 교", "3학년"]])
        self.assertEqual(result["universityName"], "가상대학교")

    def test_issuer_normalization_preserves_conflicting_school_and_english_spaces(self):
        with self.assertRaises(UnreadableDocument):
            extract_enrollment([["재학증명서", "학교명: 가상대학교", "다 른 대 학 교 총 장", "2학년"]])
        result = extract_enrollment([["Certificate of Enrollment", "Example National University", "Year: 2"]])
        self.assertEqual(result["universityName"], "Example National University")

    def test_school_box_beside_address_remains_readable(self):
        result = {"rec_texts": ["가상대학교", "주소: 예시시 예시로 1", "재 학 증 명 서", "학년: 3"],
                  "rec_polys": [
                      [[0, 0], [100, 0], [100, 20], [0, 20]],
                      [[140, 0], [400, 0], [400, 20], [140, 20]],
                      [[100, 60], [300, 60], [300, 90], [100, 90]],
                      [[100, 120], [200, 120], [200, 140], [100, 140]],
                  ]}
        value = extract_enrollment([enrollment_reading_lines(result)])
        self.assertEqual(value, {"universityName": "가상대학교", "campusName": None,
                                 "gradeLevel": 3, "semesterCount": None})

    def test_bilingual_logo_uses_korean_name_but_other_issuers_conflict(self):
        result = {"rec_texts": ["가상대학교", "EXAMPLE UNIVERSITY", "재학증명서", "학년: 3"],
                  "rec_polys": [[[x, y], [x + 150, y], [x + 150, y + 20], [x, y + 20]]
                                for x, y in [(0, 0), (200, 0), (0, 60), (0, 120)]]}
        self.assertEqual(extract_enrollment([enrollment_reading_lines(result)])["universityName"], "가상대학교")
        result["rec_polys"][1] = [[200, 200], [350, 200], [350, 220], [200, 220]]
        with self.assertRaises(UnreadableDocument):
            extract_enrollment([enrollment_reading_lines(result)])

    def test_printed_issuer_precedes_logo_but_not_explicit_school_field(self):
        self.assertEqual(extract_enrollment([["재학증명서", "로고대학교", "가 상 대 학 교 총 장", "3학년"]])["universityName"], "가상대학교")
        with self.assertRaises(UnreadableDocument):
            extract_enrollment([["재학증명서", "가상대학교 총장", "다른대학교 총장", "3학년"]])

    def test_issuer_supplement_does_not_add_personal_fields(self):
        result = {"rec_texts": ["학년: 9", "가 상 대 학 교 총 장", "2025년 2학기"],
                  "rec_polys": [[[0, y], [300, y], [300, y + 20], [0, y + 20]] for y in (0, 50, 100)]}
        self.assertEqual(enrollment_issuer_lines(result), ["가 상 대 학 교 총 장"])

    def test_box_reader_preserves_separate_school_label_value_order(self):
        result = {"rec_texts": ["재학증명서", "학교명:", "가상대학교", "학년: 2"],
                  "rec_polys": [[[0, y], [200, y], [200, y + 20], [0, y + 20]] for y in (0, 50, 100, 150)]}
        value = extract_enrollment([enrollment_reading_lines(result)])
        self.assertEqual((value["universityName"], value["gradeLevel"]), ("가상대학교", 2))

    def test_rejects_missing_conflicting_invalid_or_wrong_document(self):
        for lines in (("학년 0",), ("1학년", "2학년"), ("이수 학기 수: 3", "등록 학기 수: 4"),
                      ("학년도: 2026",), ("2026학년도 2학기",), ("학기 수: 0",)):
            with self.subTest(lines=lines), self.assertRaises(UnreadableDocument):
                self.extract(*lines)
        with self.assertRaises(UnreadableDocument):
            extract_enrollment([["성적증명서", "학교명: 숭실대학교", "3학년"]])

    def test_internal_endpoint_uses_enrollment_parser_and_does_not_return_raw_text(self):
        with patch("main.create_engine", return_value=object()), TestClient(app) as client:
            expected = self.extract("2학년")
            with patch("main.recognize_document", return_value=expected) as recognize:
                response = client.post("/student/enrollment", content=b"%PDF-test", headers={"Content-Type": "application/pdf"})
                self.assertEqual(response.status_code, 200)
                self.assertEqual(response.json(), expected)
                self.assertEqual(recognize.call_args.args[3], extract_enrollment)
                self.assertEqual(recognize.call_args.kwargs["line_reader"], enrollment_reading_lines)
                self.assertEqual(recognize.call_args.kwargs["issuer_reader"], enrollment_issuer_lines)
                self.assertEqual(response.headers["cache-control"], "no-store")
            with patch("main.recognize_document", side_effect=UnreadableDocument()):
                self.assertEqual(client.post("/student/enrollment", content=b"test", headers={"Content-Type": "image/png"}).status_code, 422)
