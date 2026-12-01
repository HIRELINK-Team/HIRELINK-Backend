import unittest
from unittest.mock import patch
from fastapi.testclient import TestClient
from main import app
from academic import extract_transcript, extract_topik, transcript_reading_lines
from recognition import UnreadableDocument


class AcademicExtractionTest(unittest.TestCase):
    def transcript(self, *lines):
        return extract_transcript([["성적증명서", *lines]])

    def test_latest_term_not_last_printed_row_or_cumulative_average(self):
        for blocks in (("2025년 1학기 평점평균 3.12", "2025년 2학기 평균평점: 4.24 / 4.5"),
                       ("2025년 2학기 평균평점: 4.24 / 4.5", "2025년 1학기 평점평균 3.12")):
            result = self.transcript(*blocks, "누적 평점평균 3.50")
            self.assertEqual(result, {"academicYear": 2025, "semester": "SECOND", "averageGpa": "4.24", "topikLevel": None})

    def test_term_order_across_year_and_season_and_zero_gpa(self):
        self.assertEqual(self.transcript("2025년 겨울학기 평균학점 4.0", "2026학년도 제 1학기", "평균 학점:", "0.00")["averageGpa"], "0.00")
        self.assertEqual(self.transcript("2026 하계학기 GPA: 4.2", "2026 1학기 GPA: 3.2")["semester"], "SUMMER")

    def test_never_falls_back_to_older_term_or_total(self):
        for lines in (("2025년 1학기 평균평점 3.0", "2025년 2학기 과목 성적 4.5"),
                      ("2025년 2학기", "누적 평점평균 4.24"),
                      ("2025년 2학기 평균평점 4.1", "평균학점 4.2"),
                      ("평점평균 4.24",), ("2025년 2학기 평균학점 -1.0",)):
            with self.subTest(lines=lines), self.assertRaises(UnreadableDocument):
                self.transcript(*lines)
        with self.assertRaises(UnreadableDocument):
            extract_transcript([["재학증명서", "2025년 2학기 평균평점 4.24"]])

    def layout(self, entries):
        return {"rec_texts": [text for text, x, y, width in entries],
                "rec_polys": [[[x, y], [x + width, y], [x + width, y + 15], [x, y + 15]]
                              for text, x, y, width in entries]}

    def test_parallel_term_columns_do_not_mix_same_row_gpas(self):
        result = self.layout([
            ("성 적 증 명 서", 200, 0, 180),
            ("[2024-1학기]", 30, 70, 110), ("[2025-1학기]", 330, 70, 110),
            ("평점평균: 2.70", 30, 140, 150), ("평점평균:", 330, 140, 90), ("3.21", 430, 140, 50),
            ("[2024-2학기]", 30, 210, 110),
            ("평점평균: 2.80", 30, 280, 150),
            ("총평점평균: 3.99", 330, 280, 180),
        ])
        value = extract_transcript([transcript_reading_lines(result)])
        self.assertEqual((value["academicYear"], value["semester"], value["averageGpa"]),
                         (2025, "FIRST", "3.21"))

    def test_parallel_column_without_latest_gpa_still_fails(self):
        result = self.layout([
            ("성적증명서", 150, 0, 180),
            ("2024년 2학기", 30, 70, 110), ("2025년 1학기", 330, 70, 110),
            ("평점평균: 4.20", 30, 140, 150), ("총평점평균: 4.10", 330, 140, 180),
        ])
        with self.assertRaises(UnreadableDocument):
            extract_transcript([transcript_reading_lines(result)])

    def test_single_column_and_seasonal_terms_keep_existing_policy(self):
        result = self.layout([
            ("성적증명서", 30, 0, 180),
            ("2025년 2학기", 30, 70, 110), ("평점평균: 3.70", 30, 140, 150),
            ("2025년 겨울학기", 30, 210, 135), ("평점평균: 3.80", 30, 280, 150),
        ])
        value = extract_transcript([transcript_reading_lines(result)])
        self.assertEqual((value["semester"], value["averageGpa"]), ("WINTER", "3.80"))

    def test_topik_grade_is_not_total_score_or_exam_number(self):
        for level in range(1, 7):
            result = extract_topik([["TOPIK 성적증명서", "제99회", "총점: 250", f"등급: {level}급"]])
            self.assertEqual(result["topikLevel"], level)
            self.assertIsNone(result["averageGpa"])
        for lines in (("등급 7",), ("등급 0",), ("등급 3", "등급 4"), ("총점 250",)):
            with self.subTest(lines=lines), self.assertRaises(UnreadableDocument):
                extract_topik([["한국어능력시험 성적표", *lines]])

    def test_internal_routes_and_unreadable_errors(self):
        with patch("main.create_engine", return_value=object()), TestClient(app) as client:
            for kind, parser in (("transcript", extract_transcript), ("topik", extract_topik)):
                with patch("main.recognize_document", return_value={"topikLevel": 3}) as recognize:
                    result = client.post(f"/student/{kind}", content=b"%PDF-test", headers={"Content-Type": "application/pdf"})
                    self.assertEqual(result.status_code, 200)
                    self.assertEqual(recognize.call_args.args[3], parser)
                    if kind == "transcript":
                        self.assertEqual(recognize.call_args.kwargs["line_reader"], transcript_reading_lines)
                    self.assertEqual(result.headers["cache-control"], "no-store")
                with patch("main.recognize_document", side_effect=UnreadableDocument()):
                    self.assertEqual(client.post(f"/student/{kind}", content=b"test", headers={"Content-Type": "image/png"}).status_code, 422)
