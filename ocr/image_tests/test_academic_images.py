"""Synthetic PDFs only. User certificates must never be committed or uploaded."""
import unittest
from pathlib import Path
from unittest.mock import patch

from fastapi.testclient import TestClient
from main import app
from recognition import create_engine


class AcademicImageTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.engine = create_engine()

    def recognize(self, kind, filename):
        with patch("main.create_engine", return_value=self.engine), TestClient(app) as client:
            response = client.post("/student/" + kind,
                                   content=(Path(__file__).parent / "fixtures" / filename).read_bytes(),
                                   headers={"Content-Type": "application/pdf"})
        self.assertEqual(response.status_code, 200, response.text)
        self.assertEqual(response.headers["cache-control"], "no-store")
        return response.json()

    def test_enrollment_bilingual_logo_and_spaced_issuer(self):
        self.assertEqual(self.recognize("enrollment", "enrollment-synthetic.pdf"), {
            "universityName": "가상대학교", "campusName": None, "gradeLevel": 3, "semesterCount": None,
        })

    def test_parallel_transcript_columns_and_different_cumulative_gpa(self):
        self.assertEqual(self.recognize("transcript", "transcript-columns-synthetic.pdf"), {
            "academicYear": 2025, "semester": "FIRST", "averageGpa": "3.21", "topikLevel": None,
        })
