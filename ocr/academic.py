import re
import unicodedata
from decimal import Decimal, InvalidOperation
from recognition import UnreadableDocument, reading_lines
from student_document_errors import UnreadableStudentFields


TERM_HEADER = re.compile(r"(?<!\d)(20\d{2}|19\d{2})\s*(?:학년도|년도|년)?\s*[-./:]?\s*(?:제\s*)?(1|2|여름|겨울|하계|동계)\s*(?:계절\s*)?학기")


def transcript_reading_lines(result):
    """Read parallel semester columns top-to-bottom before moving right."""
    headers = []
    for text, polygon in zip(result["rec_texts"], result["rec_polys"]):
        if TERM_HEADER.search(unicodedata.normalize("NFKC", text)):
            xs, ys = [float(p[0]) for p in polygon], [float(p[1]) for p in polygon]
            headers.append(((min(xs) + max(xs)) / 2, min(ys), max(xs) - min(xs)))
    groups = []
    for x, y, width in sorted(headers):
        if groups and abs(x - groups[-1][0]) <= max(width, groups[-1][2]) * 0.6:
            continue
        groups.append((x, y, width))
    if len(groups) < 2:
        return reading_lines(result)
    boundaries = [(left[0] + right[0]) / 2 for left, right in zip(groups, groups[1:])]
    top = min(y for _, y, _ in headers)
    sections = [{"rec_texts": [], "rec_polys": []} for _ in range(len(groups) + 1)]
    for text, polygon in zip(result["rec_texts"], result["rec_polys"]):
        xs, ys = [float(p[0]) for p in polygon], [float(p[1]) for p in polygon]
        center_x = (min(xs) + max(xs)) / 2
        section = 0 if max(ys) < top else 1 + sum(center_x > edge for edge in boundaries)
        sections[section]["rec_texts"].append(text)
        sections[section]["rec_polys"].append(polygon)
    return [line for section in sections for line in reading_lines(section)]


def normalized(pages):
    return "\n".join(" ".join(unicodedata.normalize("NFKC", line).split()) for page in pages for line in page)


def extract_transcript(pages):
    text = normalized(pages)
    if not re.search(r"성\s*적\s*증\s*명\s*서|academic\s+transcript|transcript\s+of", text, re.I):
        raise UnreadableDocument()
    headers = list(TERM_HEADER.finditer(text))
    if not headers:
        raise UnreadableStudentFields("latestSemesterAverageGpa")
    terms = {}
    rank = {"1": 1, "여름": 2, "하계": 2, "2": 3, "겨울": 4, "동계": 4}
    for i, header in enumerate(headers):
        key = (int(header[1]), rank[header[2]])
        block = text[header.end():headers[i+1].start() if i+1 < len(headers) else len(text)]
        # 누적/전체 평점은 최신 학기 평점으로 사용하지 않는다.
        block = re.split(r"누적|총\s*평점|전체|cumulative|overall", block, flags=re.I)[0]
        values = re.findall(r"(?:평점\s*평균|평균\s*평점|평균\s*학점|(?:semester\s+)?GPA)\s*[:：]?\s*(\d+(?:\.\d{1,4})?)(?![\d.])", block, re.I)
        terms.setdefault(key, []).extend(values)
    key = max(terms)
    values = set(terms[key])
    if len(values) != 1:
        raise UnreadableStudentFields("latestSemesterAverageGpa")
    try:
        value = Decimal(next(iter(values)))
        if value < 0 or value >= 1000000:
            raise UnreadableStudentFields("latestSemesterAverageGpa")
    except InvalidOperation:
        raise UnreadableStudentFields("latestSemesterAverageGpa")
    return {"academicYear": key[0], "semester": {1:"FIRST",2:"SUMMER",3:"SECOND",4:"WINTER"}[key[1]], "averageGpa": str(value), "topikLevel": None}


def extract_topik(pages):
    text = normalized(pages)
    if not re.search(r"TOPIK|한국어\s*능력\s*시험", text, re.I) or not re.search(r"성적|score|result|certificate", text, re.I):
        raise UnreadableDocument()
    values = set(int(v) for v in re.findall(r"(?:등급|급수|level|grade)\s*[:：]?\s*([0-9]+)(?:\s*급)?", text, re.I))
    if not values:
        values = set(int(v) for v in re.findall(r"(?<!\d)([0-9]+)\s*급", text))
    if len(values) != 1 or not 1 <= next(iter(values)) <= 6:
        raise UnreadableStudentFields("topikLevel")
    return {"academicYear": None, "semester": None, "averageGpa": None, "topikLevel": next(iter(values))}
