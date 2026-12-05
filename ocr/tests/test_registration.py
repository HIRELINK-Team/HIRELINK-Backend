import unittest
from unittest.mock import patch
from fastapi.testclient import TestClient
from main import app
from recognition import UnreadableDocument
from registration import extract_front, extract_back


FRONT = ["외국인등록증 Residence Card", "등록번호: 000101-5000000", "성명: TEST STUDENT",
         "국적: VIETNAM", "체류자격: D-2", "발급일자: 2020.01.01"]


class RegistrationExtractionTest(unittest.TestCase):
    def test_front_extracts_labels_and_never_invents_missing_fields(self):
        result = extract_front([FRONT])
        self.assertEqual(result, {"name": "TEST STUDENT", "nationality": "VIETNAM", "visaCode": "D-2",
                                  "registrationNumber": "0001015000000", "issueDate": "2020-01-01"})
        for lines in [FRONT[:-1], FRONT + ["발급일자: 2021.01.01"], FRONT + ["등록번호: 000101-6000000"],
                      [line.replace("2020.01.01", "2020.02.30") for line in FRONT],
                      [line.replace("D-2", "UNKNOWN") for line in FRONT], FRONT[1:]]:
            with self.subTest(lines=lines), self.assertRaises(UnreadableDocument):
                extract_front([lines])

    def test_english_labels_next_lines_and_detailed_visa(self):
        result = extract_front([["Residence Card", "Registration Number", "0001015000000", "Full Name", "TEST STUDENT",
                                 "Nationality: VN", "Status of Stay: D - 2 - 2", "Date of Issue: 2020-01-01"]])
        self.assertEqual(result["visaCode"], "D-2-2")

    def test_country_region_and_bilingual_labels_on_same_or_following_rows(self):
        for nationality in ["국가 / 지역: VIETNAM", "국 가 / 지 역 Country/Region VIETNAM",
                            "국가/지역 (Country/Region): VIETNAM"]:
            with self.subTest(nationality=nationality):
                lines = ["외국인등록증 Residence Card", "외국인등록번호 Registration No. 000101-5000000",
                         "성명 Name TEST STUDENT", nationality, "체류자격 Status 유학(D-2)",
                         "발급일자 Issue Date 2024.01.01"]
                result = extract_front([lines])
                self.assertEqual(result["nationality"], "VIETNAM")
                self.assertEqual(result["registrationNumber"], "0001015000000")
                self.assertEqual(result["visaCode"], "D-2")
        lines = ["Residence Card", "외국인등록번호", "(Registration Number)", "000101-5000000",
                 "성명", "(Name)", "TEST STUDENT", "국가 / 지역", "(Country/Region)", "VIETNAM",
                 "체류자격", "(Status)", "유학(D-2)", "발급일자", "(Issue Date)", "2024.01.01"]
        result = extract_front([lines])
        self.assertEqual(result["nationality"], "VIETNAM")
        self.assertEqual(result["issueDate"], "2024-01-01")

    def test_registration_number_is_taken_only_from_its_label(self):
        self.assertEqual(extract_front([FRONT + ["기타 번호: 000101-6000000"]])["registrationNumber"],
                         "0001015000000")
        for number_line in ["000101-5000000", "외국인등록번호: 판독불가", "외국인등록번호: 123456-123456",
                            "외국인등록번호: 000101-5******", "외국인등록번호: 000101-5000000 000101-6000000"]:
            with self.subTest(number_line=number_line), self.assertRaises(UnreadableDocument):
                extract_front([[FRONT[0], number_line, *FRONT[2:], "다른 번호: 000101-5000000"]])

    def test_permanent_resident_card_is_parsed_without_bypassing_eligibility(self):
        for title in ["영주증", "PERMANENT RESIDENT CARD"]:
            lines = [title, "외국인등록번호: 000101-5000000", "성명: TEST STUDENT",
                     "국가 / 지역: VIETNAM", "체류자격 Status: 영주(F-5)", "발급일자: 2024.01.01"]
            self.assertEqual(extract_front([lines])["visaCode"], "F-5")

    def test_printed_number_is_transcribed_without_silently_correcting_digits(self):
        for number in ["123456-1234567", "723456-1234567"]:
            lines = [FRONT[0], "외국인등록번호: " + number, *FRONT[2:]]
            self.assertEqual(extract_front([lines])["registrationNumber"], number.replace("-", ""))

    def test_translated_name_does_not_override_primary_name(self):
        lines = FRONT + ["Name (테스트)"]
        self.assertEqual(extract_front([lines])["name"], "TEST STUDENT")
        with self.assertRaises(UnreadableDocument):
            extract_front([FRONT + ["Name ANOTHER STUDENT"]])

    def test_bullet_before_address_does_not_become_an_expiry_value(self):
        lines = ["일련번호 1-023-111-1111", "영주증유효기간:2033.04.01", "(Card Expires)",
                 "•체류지(Address)", "신고일 체류지", "2023.04.01 예시 주소"]
        self.assertEqual(extract_back([lines]), {"stayExpiresOn": "2033-04-01", "serialNumber": "10231111111",
                                                 "reportDate": "2023-04-01"})

    def test_conflicting_labels_and_visa_codes_still_fail(self):
        for lines in [FRONT + ["국가 / 지역: KOREA"],
                      [line.replace("D-2", "유학(D-2) 또는 영주(F-5)") for line in FRONT],
                      [line.replace("D-2", "유학(D-2") for line in FRONT],
                      [line.replace("D-2", "유학") for line in FRONT]]:
            with self.subTest(lines=lines), self.assertRaises(UnreadableDocument):
                extract_front([lines])

    def test_card_expiry_and_grouped_serial_ignore_address_report_dates(self):
        for expiry in ["영주증 유효기간: 2033.04.01", "영주증 유효기간 (Card Expires): 2033.04.01",
                       "Card Expires: 2033.04.01"]:
            lines = ["일련번호 1-023-111-1111", expiry, "체류지(Address)", "신고일 체류지",
                     "2023.04.01 테스트 주소", "2099.01.01 다른 주소"]
            with self.subTest(expiry=expiry):
                self.assertEqual(extract_back([lines]), {"stayExpiresOn": "2033-04-01",
                                                         "serialNumber": "10231111111", "reportDate": "2099-01-01"})
        lines = ["일련번호", "(Serial Number)", "1 - 023 - 111 - 1111", "영주증 유효기간",
                 "(Card Expires)", "2033.04.01", "체류지(Address)", "신고일 2023.04.01"]
        self.assertEqual(extract_back([lines])["serialNumber"], "10231111111")

    def test_residence_card_back_returns_permission_and_address_report_dates(self):
        lines = ["일련번호1-023-111-1111", "체류기간(Duration of Stay)", "허가일자 만료일자 확인",
                 "2023.04.01 2025.04.01 서울", "·체류지(Address)", "신고일 체류지",
                 "S 서울시 양천구 목동동로 158", "2023.04.01 양천로얄그린빌 1405동 1202호",
                 "유효 및 취업가능 확인 www.hikorea.go.kr", "2029.01.01"]
        self.assertEqual(extract_back([lines]), {
            "stayExpiresOn": "2025-04-01", "serialNumber": "10231111111",
            "permitDate": "2023-04-01", "reportDate": "2023-04-01"})

    def test_malformed_grouped_serial_and_conflicting_card_expiry_fail(self):
        for serial in ["1-023-111-111", "10-23-111-1111", "1-023-III-1111", "1-023-111-1111 123", ""]:
            with self.subTest(serial=serial), self.assertRaises(UnreadableDocument):
                extract_back([["일련번호: " + serial, "Card Expires: 2033.04.01"]])
        with self.assertRaises(UnreadableDocument):
            extract_back([["Card Expires: 2033.04.01", "영주증 유효기간: 2034.04.01"]])

    def test_front_extracts_changed_visa_without_deciding_service_eligibility(self):
        for visa in ["D-10", "F-2", "E-7", "H-1"]:
            with self.subTest(visa=visa):
                result = extract_front([[line.replace("D-2", visa) for line in FRONT]])
                self.assertEqual(result["visaCode"], visa)

    def test_expiry_uses_label_or_latest_permission_row_not_other_dates(self):
        for value in ["2027.07.27", "2026.07.28 ~ 2027.07.27"]:
            result = extract_back([["체류기간 만료일: " + value, "일련번호: 00000000001", "발급일: 2099.01.01"]])
            self.assertEqual(result, {"stayExpiresOn": "2027-07-27", "serialNumber": "00000000001"})
        result = extract_back([["허가일자 만료일자", "2020.01.01 2028.01.01", "2026.01.01 2027.01.01",
                                "체류지 변경", "2099.01.01", "일련번호: 00000000001"]])
        self.assertEqual(result["stayExpiresOn"], "2027-01-01")
        self.assertEqual(result["permitDate"], "2026-01-01")
        self.assertNotIn("reportDate", result)

    def test_ambiguous_missing_or_invalid_expiry_and_serial_fail_closed(self):
        for lines in [["발급일: 2027.01.01"], ["체류기간 만료일: 2027.02.30"],
                      ["체류기간 만료일: 2027.01.01", "체류기간 만료일: 2028.01.01"],
                      ["허가일자 만료일자", "2026.01.01 2027.01.01", "2026.01.01 2028.01.01"],
                      ["허가일자 만료일자", "2026.01.01 날짜인식불가"],
                      ["체류기간 만료일: 2027.01.01", "일련번호: 123"],
                      ["체류기간 만료일: 2028.01.01 ~ 2027.01.01"]]:
            with self.subTest(lines=lines), self.assertRaises(UnreadableDocument):
                extract_back([lines])
        self.assertIsNone(extract_back([["체류기간 만료일: 2027.01.01"]])["serialNumber"])

    def test_registration_routes_only_accept_images_and_keep_errors_private(self):
        with patch("main.create_engine", return_value=object()), TestClient(app) as client:
            for side, extractor in [("front", extract_front), ("back", extract_back)]:
                with patch("main.recognize_document", return_value={"test": "result"}) as recognize:
                    response = client.post("/registration/" + side, content=b"image", headers={"Content-Type": "image/jpeg"})
                    self.assertEqual(response.status_code, 200)
                    self.assertEqual(response.headers["Cache-Control"], "no-store")
                    self.assertIs(recognize.call_args.args[3], extractor)
                    self.assertTrue(recognize.call_args.kwargs["registration_card"])
                    recognize.reset_mock()
                    response = client.post("/registration/" + side, content=b"%PDF-test", headers={"Content-Type": "application/pdf"})
                    self.assertEqual(response.status_code, 415)
                    recognize.assert_not_called()
                with patch("main.recognize_document", side_effect=UnreadableDocument("sensitive")):
                    response = client.post("/registration/" + side, content=b"image", headers={"Content-Type": "image/png"})
                    self.assertEqual(response.status_code, 422)
                    self.assertNotIn("sensitive", response.text)

    def test_webp_is_allowed_only_for_card_images_with_existing_size_limit(self):
        with patch("main.create_engine", return_value=object()), TestClient(app) as client:
            with patch("main.recognize_document", return_value={"test": "result"}) as recognize:
                for side, extractor in [("front", extract_front), ("back", extract_back)]:
                    response = client.post("/registration/" + side, content=b"webp", headers={"Content-Type": "image/webp"})
                    self.assertEqual(response.status_code, 200)
                    self.assertEqual(recognize.call_args.args[2], "image/webp")
                    self.assertIs(recognize.call_args.args[3], extractor)
                recognize.reset_mock()
                for path in ["/recognize", "/student/enrollment", "/student/transcript", "/student/topik", "/registration/stay-document"]:
                    response = client.post(path, content=b"webp", headers={"Content-Type": "image/webp"})
                    self.assertEqual(response.status_code, 415)
                for side in ["front", "back"]:
                    response = client.post("/registration/" + side, content=b"x" * (5 * 1024 * 1024 + 1), headers={"Content-Type": "image/webp"})
                    self.assertEqual(response.status_code, 413)
                recognize.assert_not_called()
