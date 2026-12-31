#!/usr/bin/env python3
"""Live smoke checks for AliceSW's API and JavaScript-rendered chapter reader."""
import asyncio
import json
import re
import urllib.error
import urllib.parse
import urllib.request

from playwright.async_api import async_playwright

BASE = "https://alicesw5.homes"
SITE = BASE
USER_AGENT = (
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)
HEADERS = {
    "User-Agent": USER_AGENT,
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
        body = error.read().decode("utf-8", errors="replace").strip().replace("\\n", " ")
        raise RuntimeError(f"{path}: HTTP {error.code}; body={body[:180]!r}") from error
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


async def check_public_reader_fallback(chapter_id):
    url = f"{SITE}/read/{chapter_id}"
    selector_script = """
    () => {
      const semanticSelectors = [
        "[class*=chapter-content]",
        "[class*=chapter-body]",
        "[class*=reader-content]",
        "[class*=read-content]",
        "[class*=chapter-text]"
      ];
      const candidates = [];
      for (const selector of semanticSelectors) {
        for (const element of document.querySelectorAll(selector)) {
          if ((element.innerText || "").trim().length >= 20 && !candidates.includes(element)) {
            candidates.push(element);
          }
        }
      }
      candidates.sort((a, b) =>
        (b.innerText || "").trim().length - (a.innerText || "").trim().length
      );
      const root = candidates[0] || document.querySelector("article") ||
                   document.querySelector("main") || document.body;
      const matching = Array.from(root.querySelectorAll(
        "p, [data-line], .wtr-line, [class*=paragraph], [class*=line]"
      ));
      const leaves = matching.filter(node =>
        (node.innerText || "").trim().length > 0 &&
        !matching.some(other => other !== node && node.contains(other))
      );
      const blocks = leaves.map(node => (node.innerText || "").trim()).filter(Boolean);
      const text = (blocks.length ? blocks.join("\\n") : (root.innerText || "")).trim();
      return {
        text,
        htmlLength: (root.outerHTML || "").length,
        selector: candidates.length ? "semantic chapter container" :
                  (root.tagName || "BODY").toLowerCase()
      };
    }
    """
    async with async_playwright() as playwright:
        browser = await playwright.chromium.launch(headless=True)
        try:
            page = await browser.new_page(user_agent=USER_AGENT, locale="zh-CN")
            response = await page.goto(url, wait_until="domcontentloaded", timeout=45_000)
            if response is None:
                raise RuntimeError("AliceSW reader navigation returned no HTTP response")
            if response.status >= 400:
                raise RuntimeError(f"AliceSW public reader returned HTTP {response.status}")
            try:
                await page.wait_for_function(
                    """() => {
                      const semanticSelectors = [
                        "[class*=chapter-content]", "[class*=chapter-body]",
                        "[class*=reader-content]", "[class*=read-content]",
                        "[class*=chapter-text]"
                      ];
                      const candidates = [];
                      for (const selector of semanticSelectors) {
                        for (const element of document.querySelectorAll(selector)) {
                          if ((element.innerText || "").trim().length >= 20 && !candidates.includes(element)) {
                            candidates.push(element);
                          }
                        }
                      }
                      candidates.sort((a, b) =>
                        (b.innerText || "").trim().length - (a.innerText || "").trim().length
                      );
                      const root = candidates[0] || document.querySelector("article") ||
                                   document.querySelector("main") || document.body;
                      const matching = Array.from(root.querySelectorAll(
                        "p, [data-line], .wtr-line, [class*=paragraph], [class*=line]"
                      ));
                      const leaves = matching.filter(node =>
                        (node.innerText || "").trim().length > 0 &&
                        !matching.some(other => other !== node && node.contains(other))
                      );
                      const blocks = leaves.map(node => (node.innerText || "").trim()).filter(Boolean);
                      const text = (blocks.length ? blocks.join("\\n") : (root.innerText || "")).trim();
                      return text.length >= 200;
                    }""",
                    timeout=45_000,
                )
            except Exception as error:
                title = await page.title()
                preview = (await page.locator("body").inner_text())[:240].replace("\\n", " ")
                raise RuntimeError(
                    f"AliceSW reader did not render chapter text (title={title!r}, body={preview!r})"
                ) from error

            result = await page.evaluate(selector_script)
            text = result.get("text", "").strip()
            if len(text) < 200:
                raise RuntimeError(
                    "AliceSW rendered page but extraction found too little chapter text "
                    f"({len(text)} chars, selector={result.get('selector')}, "
                    f"html={result.get('htmlLength')})"
                )
            print(
                "PASS public website chapter fallback "
                f"({len(text)} characters; {result.get('selector')})"
            )
            return text
        finally:
            await browser.close()


def check(label, fn):
    result = fn()
    print(f"PASS {label}")
    return result


async def main():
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

    english_query = urllib.parse.quote("fantasy")
    english_search = check(
        "English-query search endpoint",
        lambda: get_json(f"/api/v1/search/books?q={english_query}&page=1&page_size=10"),
    )
    assert isinstance(items(english_search), list), "English search response has an unexpected shape"

    candidates = [
        book for book in books + found
        if isinstance(book, dict) and book.get("id") and int(book.get("chapter_count") or 0) >= 4
    ]
    assert candidates, "catalogues contained no books with at least four chapters"
    # Prefer a reasonably sized multi-chapter book, but never a three-chapter preview.
    bounded = [book for book in candidates if int(book.get("chapter_count") or 0) <= 200]
    candidates = bounded or candidates
    candidates.sort(key=lambda book: int(book.get("chapter_count") or 0), reverse=True)
    book = candidates[0]
    book_no = book.get("book_no") or book.get("book_number") or book.get("no") or book["id"]
    print(f"INFO selected regression book id={book['id']} book_no={book_no} advertised_chapters={book.get('chapter_count')}")

    by_no_payload = check("current public book-number lookup", lambda: get_json(f"/api/v1/books/by-no/{book_no}"))
    by_no = unwrap(by_no_payload)
    assert isinstance(by_no, dict) and (by_no.get("id") or by_no.get("book_id")), "book-number lookup did not return an internal ID"
    book_id = by_no.get("id") or by_no.get("book_id")
    detail_payload = check("book detail endpoint", lambda: get_json(f"/api/v1/books/{book_id}"))
    detail = unwrap(detail_payload)
    assert isinstance(detail, dict) and detail.get("title"), "book detail is missing title"

    async with async_playwright() as playwright:
        browser = await playwright.chromium.launch(headless=True)
        try:
            page = await browser.new_page(user_agent=USER_AGENT, locale="zh-CN")
            response = await page.goto(f"{SITE}/books/{book_no}", wait_until="domcontentloaded", timeout=45_000)
            assert response is not None and response.status < 400, "current public /books/{book_no} route failed"
            await page.wait_for_function(
                "() => (document.body.innerText || '').trim().length > 100",
                timeout=30_000,
            )
            print("PASS current public book detail route /books/{book_no}")
        finally:
            await browser.close()

    catalogue_payload = check(
        "complete chapter catalogue endpoint",
        lambda: get_json(f"/api/v1/books/{book_id}/chapters", timeout=180),
    )
    chapters = items(catalogue_payload)
    assert chapters, "chapter catalogue returned no chapters"

    def chapter_order(item):
        # chapter_no is the API identifier, not necessarily the display order.
        raw = item.get("chapter_number") or item.get("display_number") or item.get("order")
        if raw is None:
            raw = item.get("chapter_no") or item.get("id")
        match = re.search(r"\d+", str(raw))
        return int(match.group(0)) if match else 0

    chapters = sorted(chapters, key=chapter_order)
    sample = [
        (item.get("chapter_number"), item.get("display_number"), item.get("chapter_no"), item.get("id"))
        for item in chapters[:5]
    ]
    print(f"INFO selected book chapter catalogue returned {len(chapters)} entries; order sample={sample}")
    assert len(chapters) >= 4, "multi-chapter book returned fewer than four catalogue entries"
    first_three = chapters[:3]
    chapter = first_three[0]
    chapter_no = chapter.get("chapter_no") or chapter.get("chapter_number") or chapter.get("id")
    assert chapter_no is not None, "first chapter has no chapter number"
    website_chapter_id = chapter.get("id") or chapter.get("chapter_id") or chapter_no
    print(
        "INFO first chapter identifiers "
        f"api={chapter_no} website={website_chapter_id} fields={','.join(sorted(chapter.keys()))}"
    )

    try:
        chapter_payload = check(
            "chapter content endpoint",
            lambda: get_json(f"/api/v1/chapters/{chapter_no}"),
        )
    except RuntimeError as error:
        if "HTTP 403" not in str(error):
            raise
        print(f"INFO legacy chapter API denied access: {error}")
        print("INFO validating public reader fallback for the first three chapters")
        for index, item in enumerate(first_three, start=1):
            api_id = item.get("chapter_no") or item.get("chapter_number") or item.get("id")
            site_id = item.get("id") or item.get("chapter_id") or api_id
            print(f"INFO checking free chapter {index}: api={api_id} website={site_id}")
            await check_public_reader_fallback(site_id)
    else:
        chapter_data = unwrap(chapter_payload)
        assert isinstance(chapter_data, dict), "chapter response is not an object"
        if chapter_data.get("can_read") is False:
            print("INFO selected chapter is locked for guest access; API access-control response is valid")
        else:
            assert chapter_data.get("content"), "chapter response has no content"

    assert len(chapters) >= 4, "selected regression book did not return a fourth chapter"
    fourth = chapters[3]
    fourth_no = fourth.get("chapter_no") or fourth.get("chapter_number") or fourth.get("id")
    assert fourth_no is not None, "fourth chapter has no API identifier"
    try:
        fourth_payload = get_json(f"/api/v1/chapters/{fourth_no}")
        fourth_data = unwrap(fourth_payload)
        assert isinstance(fourth_data, dict), "fourth chapter response is not an object"
        if fourth_data.get("can_read") is False:
            print("PASS fourth chapter access-control response")
        else:
            assert fourth_data.get("content"), "fourth chapter returned neither content nor an access-control flag"
            print("PASS fourth chapter API content")
    except RuntimeError as error:
        message = str(error)
        guest_gate = "GUEST_LOGIN_REQUIRED" in message or "UNAUTH" in message or "LOGIN" in message
        browser_gate = "READER_TICKET_REQUIRED" in message
        if not (guest_gate or browser_gate):
            raise
        print("PASS fourth chapter reports an authenticated-reader gate")

    print(f"PASS AliceSW live smoke suite (book id {book_id}, {len(chapters)} chapters returned; chapter 4 checked)")


if __name__ == "__main__":
    asyncio.run(main())
