#!/usr/bin/env python3
"""Live smoke checks for the public AliceSW v1 API used by AliceSWProvider."""
import json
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
    chapter_no = chapters[0].get("chapter_no") or chapters[0].get("chapter_number")
    assert chapter_no is not None, "first chapter has no chapter number"

    chapter_payload = check(
        "chapter content endpoint",
        lambda: get_json(f"/api/v1/chapters/{chapter_no}"),
    )
    chapter = unwrap(chapter_payload)
    assert isinstance(chapter, dict), "chapter response is not an object"
    if chapter.get("can_read") is False:
        print("INFO first selected chapter is locked for guest access; endpoint responded correctly")
    else:
        assert chapter.get("content"), "chapter response has no content"

    print(f"PASS AliceSW live smoke suite (book id {book_id}, {len(chapters)} chapters returned)")

if __name__ == "__main__":
    main()
