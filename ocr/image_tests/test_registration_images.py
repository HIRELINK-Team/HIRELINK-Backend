"""Real engine regression. Only synthetic, non-user identity images belong here."""
import unittest
from pathlib import Path

from recognition import create_engine, recognize_document
from registration import extract_front, extract_back


FIXTURES = Path(__file__).parent / "fixtures"


class RegistrationImageTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.engine = create_engine()

    def recognize(self, filename, content_type, extractor):
        def extract(pages):
            # Diagnostics are restricted to these committed synthetic fixtures.
            print(f"Synthetic fixture {filename}: {pages}", flush=True)
            return extractor(pages)
        return recognize_document(self.engine, (FIXTURES / filename).read_bytes(),
                                  content_type, extract, max_pages=1, registration_card=True,
                                  image_threshold=128 if extractor is extract_front else None)

    def test_front_image(self):
        self.assertEqual(self.recognize("permanent-resident-front.webp", "image/webp", extract_front), {
            "name": "HONG SAMPLE", "nationality": "REPUBLIC OF UTOPIA",
            "visaCode": "F-5", "registrationNumber": "1234561234567", "issueDate": "2023-04-01",
        })

    def test_back_image(self):
        self.assertEqual(self.recognize("permanent-resident-back.jpg", "image/jpeg", extract_back), {
            "stayExpiresOn": "2033-04-01", "serialNumber": "10231111111",
        })

