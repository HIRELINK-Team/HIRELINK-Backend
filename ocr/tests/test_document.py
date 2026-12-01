from io import BytesIO
import unittest
from unittest.mock import Mock, patch

from PIL import Image

from recognition import UnreadableDocument, recognize_document


class DocumentDecodingTest(unittest.TestCase):
    def test_document_finishing_after_thirty_seconds_succeeds_within_sixty(self):
        for fmt, content_type in [("PNG", "image/png"), ("PDF", "application/pdf")]:
            with self.subTest(format=fmt), Image.new("RGB", (20, 20), "white") as image, BytesIO() as buffer:
                image.save(buffer, format=fmt)
                engine, extractor = Mock(), Mock(return_value={"recognized": True})
                engine.predict.return_value = []
                with patch("recognition.time.monotonic", side_effect=[0, 0, 59, 59]):
                    result = recognize_document(engine, buffer.getvalue(), content_type, extractor)
                self.assertEqual(result, {"recognized": True})
                extractor.assert_called_once_with([[]])
                self.assertFalse(engine.predict.call_args.args[0].any())

    def test_second_pdf_page_does_not_get_a_new_sixty_second_budget(self):
        engine, extractor = Mock(), Mock()
        engine.predict.return_value = []
        with Image.new("RGB", (20, 20), "white") as image, BytesIO() as buffer:
            image.save(buffer, format="PDF", save_all=True, append_images=[image])
            with patch("recognition.time.monotonic", side_effect=[0, 0, 35, 36, 61]), self.assertRaises(TimeoutError):
                recognize_document(engine, buffer.getvalue(), "application/pdf", extractor)
        extractor.assert_not_called()
        self.assertEqual(engine.predict.call_count, 2)
        for call in engine.predict.call_args_list:
            self.assertFalse(call.args[0].any())

    def test_issuer_footer_uses_same_deadline_and_clears_both_pixel_arrays(self):
        engine = Mock()
        engine.predict.return_value = []
        with Image.new("RGB", (100, 200), "white") as image, BytesIO() as buffer:
            image.save(buffer, format="PDF")
            with patch("recognition.time.monotonic", side_effect=[0, 0, 35, 36, 61]), self.assertRaises(TimeoutError):
                recognize_document(engine, buffer.getvalue(), "application/pdf", Mock(), issuer_reader=Mock())
        self.assertEqual(engine.predict.call_count, 2)
        for call in engine.predict.call_args_list:
            self.assertFalse(call.args[0].any())

    def test_unreadable_thresholded_card_retries_original_and_clears_pixels(self):
        from registration import extract_front
        sampled_pixels = []
        lines = ["Residence Card", "Registration No. 000101-6000000", "Name DIFFERENT PERSON",
                 "Nationality THAILAND", "Status D-2", "Issue Date 2024.02.02"]

        def predict(pixels):
            sampled_pixels.append(tuple(int(value) for value in pixels[0, 0]))
            if len(sampled_pixels) == 1:
                return []
            return [{"rec_texts": lines, "rec_polys": [
                [[0, y], [200, y], [200, y + 10], [0, y + 10]] for y in range(0, 180, 30)]}]

        engine = Mock()
        engine.predict.side_effect = predict
        with Image.new("RGB", (250, 250), (170, 170, 170)) as image, BytesIO() as buffer:
            image.save(buffer, format="PNG")
            result = recognize_document(engine, buffer.getvalue(), "image/png", extract_front,
                                        registration_card=True, image_threshold=128)
        self.assertEqual(result["name"], "DIFFERENT PERSON")
        self.assertEqual(result["registrationNumber"], "0001016000000")
        self.assertEqual(sampled_pixels, [(255, 255, 255), (170, 170, 170)])
        for call in engine.predict.call_args_list:
            self.assertFalse(call.args[0].any())

    def test_thresholded_pass_cannot_return_after_request_deadline(self):
        engine, extractor = Mock(), Mock()
        engine.predict.return_value = []
        with Image.new("RGB", (20, 20), "white") as image, BytesIO() as buffer:
            image.save(buffer, format="PNG")
            with patch("recognition.time.monotonic", side_effect=[0, 0, 61]), self.assertRaises(TimeoutError):
                recognize_document(engine, buffer.getvalue(), "image/png", extractor, image_threshold=128)
        extractor.assert_not_called()
        self.assertEqual(engine.predict.call_count, 1)
        self.assertFalse(engine.predict.call_args.args[0].any())

    def test_png_jpeg_webp_and_pdf_are_decoded_in_memory(self):
        engine = Mock()
        engine.predict.return_value = [{
            "rec_texts": ["등록번호: 123-45-67890"],
            "rec_polys": [[[0, 0], [90, 0], [90, 20], [0, 20]]],
        }]
        with Image.new("RGB", (100, 100), "white") as image:
            for fmt, content_type in [("PNG", "image/png"), ("JPEG", "image/jpeg"), ("WEBP", "image/webp"), ("PDF", "application/pdf")]:
                with self.subTest(format=fmt), BytesIO() as buffer:
                    image.save(buffer, format=fmt)
                    result = recognize_document(engine, buffer.getvalue(), content_type)
                    self.assertEqual(result, {"businessRegistrationNumber": "123-45-67890", "workplaceAddress": None})

    def test_corrupt_document_does_not_reach_model(self):
        engine = Mock()
        for content_type in ["image/png", "image/webp", "application/pdf"]:
            with self.subTest(type=content_type), self.assertRaises(UnreadableDocument):
                recognize_document(engine, b"invalid-document", content_type)
        engine.predict.assert_not_called()

    def test_webp_mime_and_decoded_format_must_match(self):
        engine = Mock()
        with Image.new("RGB", (20, 20), "white") as image:
            for fmt, content_type in [("WEBP", "image/png"), ("PNG", "image/webp")]:
                with self.subTest(format=fmt), BytesIO() as buffer:
                    image.save(buffer, format=fmt)
                    with self.assertRaises(UnreadableDocument):
                        recognize_document(engine, buffer.getvalue(), content_type)
        engine.predict.assert_not_called()
