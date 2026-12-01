# Registration OCR image fixtures

These two user-supplied specimen card images contain the fictitious identity
HONG SAMPLE / 홍샘플, REPUBLIC OF UTOPIA, and registration number 123456-1234567.
They are provided for OCR regression, not proof of identity or eligibility.
The source bytes are preserved without rewriting or improving the images.

The image suite runs the production PaddleOCR engine and parsers in CI.
It is separate from the lightweight tests, which use OCR text fixtures.
Passing extraction does not permit signup with this fictitious number/country
or an unsupported visa. Do not add real identity documents to this directory.
