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
                                  content_type, extract, max_pages=1)

    def test_front_image(self):
        self.assertEqual(self.recognize("permanent-resident-front.webp", "image/webp", extract_front), {
            "name": "HONG SAMPLE", "nationality": "REPUBLIC OF UTOPIA",
            "visaCode": "F-5", "registrationNumber": "1234561234567", "issueDate": "2023-04-01",
        })

    def test_back_image(self):
        self.assertEqual(self.recognize("permanent-resident-back.jpg", "image/jpeg", extract_back), {
            "stayExpiresOn": "2033-04-01", "serialNumber": "10231111111",
        })

    def test_front_preprocessing_diagnostic(self):
        import numpy as np
        from PIL import Image, ImageOps, ImageFilter
        from recognition import reading_lines
        with Image.open(FIXTURES / "permanent-resident-front.webp") as source:
            for threshold in (80, 128, 180):
                with ImageOps.grayscale(source).point(lambda value: 255 if value > threshold else 0).convert("RGB") as resized:
                    pixels = np.array(resized)[:, :, ::-1].copy()
                    try:
                        results = list(self.engine.predict(pixels))
                        print(f"Synthetic front threshold {threshold}: {[reading_lines(r) for r in results]}", flush=True)
                    finally:
                        pixels.fill(0)
