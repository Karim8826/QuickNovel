#!/usr/bin/env python3
"""Live smoke checks for the public AliceSW v1 API used by AliceSWProvider."""
import json
from html.parser import HTMLParser
import urllib.error
import urllib.parse
import urllib.request

BASE = "https://alicesw5.homes"
HEADERS = {
    "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
    "Accept": "application/json, text/plain, */*",
    "Accept-Language": "zh-CN,zh;q=0.9",
}

def get_json(path, timeout=40):
    request = urllib.request.Request(BASE + path, headers=HEADERS)
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            if response.status != 200:
                raise RuntimeError(f"{path}: HTTP {response.status}")
            raw = response.read().decode("utf-8")
    except urllib.error.HTTPError as error:
        raise RuntimeError(f"{path}: HTTP {error.code}") from error
    try:
        return json.loads(raw)
    except json.JSONDecodeError as error:
        raise RuntimeError(f"{path}: response was not JSON: {raw[:160]!r}") from error

def unwrap(payload):
    return payload.get("data", payload) if isinstance(payload, dict) else payload

def items(payload):
    data = unwrap(payload)
    if isinstance(data, list):
        return data
    if isinstance(data, dict):
        for key in ("items", "books", "chapters"):
            value = data.get(key)
            if isinstance(value, list):
                return value
    return []

class ChapterParagraphParser(HTMLParser):
    def __init__(self):
        super().__init__()
        self.in_paragraph = 0
        self.parts = []
        self.current = []

    def handle_starttag(self, tag, attrs):
        if tag == "p":
            self.in_paragraph += 1

    def handle_endtag(self, tag):
        if tag == "p" and self.in_paragraph:
            text = "".join(self.current).strip()
            if text:
                self.parts.append(text)
            self.current = []
            self.in_paragraph -= 1

    def handle_data(self, data):
        if self.in_paragraph:
            self.current.append(data)


def check_public_reader_fallback(chapter_id):
    url = f"https://www.alicesw.com/read/{chapter_id}"
    headers = {
        "User-Agent": HEADERS["User-Agent"],
        "Accept": "text/html,application/xhtml+xml",
        "Accept-Language": "zh-CN,zh;q=0.9",
        "Referer": "https://www.alicesw.com/",
    }
    request = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(request, timeout=30) as response:
        html = response.read().decode("utf-8", errors="replace")
    parser = ChapterParagraphParser()
    parser.feed(html)
    text = "\n".join(parser.parts)
    if len(text) < 200:
        raise RuntimeError("AliceSW public reader page did not expose readable chapter paragraphs")
    print(f"PASS public website chapter fallback ({len(text)} characters)")
    return text


def check(label, fn):
    result = fn()
    print(f"PASS {label}")
    return result

def main():
    categories = check("categories endpoint", lambda: get_json("/api/v1/categories"))
    assert isinstance(unwrap(categories), (list, dict)), "unexpected categories response"

    latest = check(
        "recently-updated catalogue",
        lambda: get_json("/api/v1/books?page=1&page_size=10&sort_by=last_chapter_at&sort_order=desc"),
    )
    books = items(latest)
    assert books, "recently-updated catalogue returned no books"

    popular = check(
        "popular catalogue",
        lambda: get_json("/api/v1/books?page=1&page_size=10&sort_by=hot&sort_order=desc"),
    )
    assert items(popular), "popular catalogue returned no books"

    query = urllib.parse.quote("玄幻")
    search = check(
        "search endpoint",
        lambda: get_json(f"/api/v1/search/books?q={query}&page=1&page_size=10"),
    )
    found = items(search)
    assert found, "Chinese search returned no books"

    # English text is accepted by the same endpoint; the Android provider
    # additionally translates it to Chinese and merges both result sets.
    english_query = urllib.parse.quote("fantasy")
    english_search = check(
        "English-query search endpoint",
        lambda: get_json(f"/api/v1/search/books?q={english_query}&page=1&page_size=10"),
    )
    assert isinstance(items(english_search), list), "English search response has an unexpected shape"

    candidates = [book for book in books + found if isinstance(book, dict) and book.get("id")]
    # Use a small catalogue for CI; choosing the largest book can make the live
    # smoke test wait over 90 seconds on AliceSW's known huge-book endpoint.
    candidates.sort(key=lambda book: int(book.get("chapter_count") or 0))
    book = candidates[0]
    book_id = book["id"]

    detail_payload = check("book detail endpoint", lambda: get_json(f"/api/v1/books/{book_id}"))
    detail = unwrap(detail_payload)
    assert isinstance(detail, dict) and detail.get("title"), "book detail is missing title"

    catalogue_payload = check(
        "complete chapter catalogue endpoint",
        lambda: get_json(f"/api/v1/books/{book_id}/chapters", timeout=180),
    )
    chapters = items(catalogue_payload)
    assert chapters, "chapter catalogue returned no chapters"
    chapter_no = chapters[0].get("chapter_no") or chapters[0].get("chapter_number") or chapters[0].get("id")
    assert chapter_no is not None, "first chapter has no chapter number"
    # The legacy API's chapter_no and the current site's /read/{id} route are
    # distinct identifiers in some catalogue responses.
    website_chapter_id = chapters[0].get("id") or chapter_no

    try:
        chapter_payload = check(
            "chapter content endpoint",
            lambda: get_json(f"/api/v1/chapters/{chapter_no}"),
        )
    except RuntimeError as error:
        if "HTTP 403" not in str(error):
            raise
        print("INFO legacy chapter API returned HTTP 403; validating the public website fallback")
        check_public_reader_fallback(website_chapter_id)
    else:
        chapter = unwrap(chapter_payload)
        assert isinstance(chapter, dict), "chapter response is not an object"
        if chapter.get("can_read") is False:
            print("INFO first selected chapter is locked for guest access; endpoint responded correctly")
        else:
            assert chapter.get("content"), "chapter response has no content"

    print(f"PASS AliceSW live smoke suite (book id {book_id}, {len(chapters)} chapters returned)")

if __name__ == "__main__":
    main()
