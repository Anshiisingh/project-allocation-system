import io

import docx
import pypdf
import pytest
from fastapi.testclient import TestClient

from nlp_service import documents
from nlp_service.main import create_app


def pdf(text: str) -> bytes:
    """A one-page PDF written out by hand, so the test needs no PDF library to make one."""
    stream = f"BT /F1 12 Tf 72 720 Td ({text}) Tj ET".encode()
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R"
        b" /Resources << /Font << /F1 5 0 R >> >> >>",
        b"<< /Length %d >>\nstream\n%s\nendstream" % (len(stream), stream),
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
    ]
    out, offsets = b"%PDF-1.4\n", []
    for number, body in enumerate(objects, 1):
        offsets.append(len(out))
        out += b"%d 0 obj\n%s\nendobj\n" % (number, body)
    table = b"".join(b"%010d 00000 n \n" % offset for offset in offsets)
    trailer = b"trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF" % len(out)
    return out + b"xref\n0 6\n0000000000 65535 f \n" + table + trailer


def word() -> bytes:
    document = docx.Document()
    document.add_paragraph("Before the table")
    table = document.add_table(rows=1, cols=2)
    table.rows[0].cells[0].text, table.rows[0].cells[1].text = "Probes", "12"
    document.add_paragraph("After the table")
    file = io.BytesIO()
    document.save(file)
    return file.getvalue()


def protected() -> bytes:
    writer = pypdf.PdfWriter(clone_from=io.BytesIO(pdf("secret")))
    writer.encrypt("password", algorithm="RC4-128")
    file = io.BytesIO()
    writer.write(file)
    return file.getvalue()


def test_reads_pdf_and_word_in_order():
    assert documents.read(pdf("Soil sensors")) == "Soil sensors"
    assert documents.read(word()) == "Before the table\nProbes | 12\nAfter the table"


@pytest.mark.parametrize(
    "content, reason",
    [
        (b"MZ not a report", "PDF or Word"),
        (b"%PDF-1.4 broken", "damaged"),
        (b"PK\x03\x04 broken", "damaged"),
        (pdf(""), "No text"),
        (protected(), "password"),
    ],
)
def test_says_why_a_file_cannot_be_read(content, reason):
    with pytest.raises(documents.Unreadable, match=reason):
        documents.read(content)


def test_a_file_that_unpacks_to_a_huge_size_is_refused(monkeypatch):
    monkeypatch.setattr(documents, "MAX_UNPACKED", 1000)
    with pytest.raises(documents.Unreadable, match="unpacked"):
        documents.read(word())


def test_endpoint(words):
    with TestClient(create_app(embedder=words)) as client:
        headers = {"Content-Type": "application/octet-stream"}
        good = client.post("/v1/documents", content=pdf("Soil sensors"), headers=headers)
        assert good.json() == {"text": "Soil sensors"}
        bad = client.post("/v1/documents", content=b"hello", headers=headers)
        assert bad.status_code == 409 and "PDF or Word" in bad.json()["detail"]
