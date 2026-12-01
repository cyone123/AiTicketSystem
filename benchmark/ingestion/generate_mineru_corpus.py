"""Generate deterministic synthetic PDFs for OCR/layout/table acceptance (ReportLab + Pillow)."""
from pathlib import Path
import hashlib
import io
import json

from PIL import Image, ImageDraw, ImageFont
from reportlab.lib.utils import ImageReader
from reportlab.pdfgen import canvas


ROOT = Path(__file__).parent / "corpus" / "mineru-pdf-acceptance"
PAGE = (595, 842)


def pdf(name):
    c = canvas.Canvas(str(ROOT / name), pagesize=PAGE, invariant=1)
    c.setTitle("Synthetic MinerU acceptance fixture")
    c.setFont("Helvetica", 12)
    return c


def title(c, text):
    c.setFont("Helvetica-Bold", 19)
    c.drawString(45, 790, text)
    c.setFont("Helvetica", 12)


def generate():
    ROOT.mkdir(parents=True, exist_ok=True)
    c = pdf("ordinary.pdf")
    title(c, "Travel reimbursement policy")
    c.drawString(45, 735, "1. Submission deadline")
    c.drawString(45, 705, "Employees must submit claims within 15 calendar days.")
    c.drawString(45, 660, "2. Approval")
    c.drawString(45, 630, "The department manager approves claims up to USD 500.")
    c.drawString(45, 60, "Page 1")
    c.save()

    c = pdf("scanned.pdf")
    image = Image.new("RGB", (1190, 1684), "white")
    draw = ImageDraw.Draw(image)
    font = ImageFont.truetype("C:/Windows/Fonts/arial.ttf", 28)
    bold = ImageFont.truetype("C:/Windows/Fonts/arialbd.ttf", 38)
    draw.text((90, 100), "Account recovery procedure", fill="black", font=bold)
    for y, text in [(220, "1. Contact the IT service desk."),
                    (290, "2. Verify your employee identity."),
                    (360, "The temporary password expires after 30 minutes."),
                    (1500, "Page 1")]:
        draw.text((90, y), text, fill="black", font=font)
    png = io.BytesIO()
    image.save(png, format="PNG")
    c.drawImage(ImageReader(io.BytesIO(png.getvalue())), 0, 0, width=PAGE[0], height=PAGE[1])
    c.save()

    c = pdf("multicolumn.pdf")
    title(c, "Incident response handbook")
    c.setStrokeColorRGB(0.8, 0.8, 0.8)
    c.line(297, 180, 297, 745)
    c.setFont("Helvetica-Bold", 14)
    c.drawString(45, 720, "1. Detection")
    c.drawString(320, 720, "2. Escalation")
    c.setFont("Helvetica", 11)
    for x, lines in [(45, ["Detect the incident first.", "Record the affected system.",
                          "Classification code: DETECT-17.", "Finish detection before escalation."]),
                     (320, ["Escalate only after detection.", "Notify the security team.",
                            "Escalation code: ESCALATE-29.", "Preserve the incident evidence."])]:
        for i, line in enumerate(lines):
            c.drawString(x, 675 - i * 30, line)
    c.drawString(45, 60, "Page 1")
    c.save()

    c = pdf("tables.pdf")
    for page in range(2):
        title(c, "Support response targets")
        c.drawString(45, 750, "Priority table - response time in minutes")
        rows = [("Priority", "Response", "Owner")]
        rows += [(f"P{page * 12 + i}", str((page * 12 + i + 1) * 10), "Service desk") for i in range(12)]
        for i, row in enumerate(rows):
            y = 710 - i * 36
            c.rect(45, y - 10, 500, 36)
            c.line(180, y - 10, 180, y + 26)
            c.line(330, y - 10, 330, y + 26)
            for x, cell in zip([55, 190, 340], row):
                c.drawString(x, y, cell)
        c.drawString(45, 60, f"Page {page + 1}")
        c.showPage()
    c.save()
    cases = [
        {"file": "ordinary.pdf", "question": "When must claims be submitted?", "expected": "15 calendar days", "page": 1},
        {"file": "scanned.pdf", "question": "When does the temporary password expire?", "expected": "30 minutes", "page": 1},
        {"file": "multicolumn.pdf", "question": "What is the escalation code?", "expected": "ESCALATE-29", "page": 1,
         "reading_order": ["DETECT-17", "Finish detection", "Escalate only", "ESCALATE-29"]},
        {"file": "tables.pdf", "question": "What is the response time for P23?", "expected": "240", "page": 2},
    ]
    for case in cases:
        case["sha256"] = hashlib.sha256((ROOT / case["file"]).read_bytes()).hexdigest()
    manifest = {"schemaVersion": "1.0", "generatorVersion": "mineru-1.0", "name": "mineru-pdf-acceptance",
                "purpose": "synthetic PDF parsing correctness only; not a performance corpus", "seed": 0,
                "expectedTotalChunks": None,
                "files": [{"name": c["file"], "byteSize": (ROOT / c["file"]).stat().st_size,
                           "sha256": c["sha256"], "expectedChunkCount": None} for c in cases]}
    (ROOT / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    (ROOT / "acceptance.json").write_text(json.dumps({"synthetic": True, "cases": cases}, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    generate()
