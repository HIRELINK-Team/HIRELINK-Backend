"""Real engine regression. Only synthetic, non-user identity images belong here."""
import unittest
from pathlib import Path
from unittest.mock import patch
from fastapi.testclient import TestClient

from main import app
from recognition import create_engine


FIXTURES = Path(__file__).parent / "fixtures"


class RegistrationImageTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.engine = create_engine()

    def recognize(self, filename, content_type, side):
        # Only engine startup is shared; decoding, prediction, extraction and
        # the actual HTTP route all run without mocked recognition results.
        with patch("main.create_engine", return_value=self.engine), TestClient(app) as client:
            response = client.post("/registration/" + side, content=(FIXTURES / filename).read_bytes(),
                                   headers={"Content-Type": content_type})
        self.assertEqual(response.status_code, 200, response.text)
        self.assertEqual(response.headers["cache-control"], "no-store")
        return response.json()

    def test_front_image(self):
        self.assertEqual(self.recognize("permanent-resident-front.webp", "image/webp", "front"), {
            "name": "HONG SAMPLE", "nationality": "REPUBLIC OF UTOPIA",
            "visaCode": "F-5", "registrationNumber": "1234561234567", "issueDate": "2023-04-01",
        })

    def test_back_image(self):
        self.assertEqual(self.recognize("permanent-resident-back.jpg", "image/jpeg", "back"), {
            "stayExpiresOn": "2033-04-01", "serialNumber": "10231111111",
            "reportDate": "2023-04-01",
        })
