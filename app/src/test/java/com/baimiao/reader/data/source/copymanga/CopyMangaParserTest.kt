package com.baimiao.reader.data.source.copymanga

import com.baimiao.reader.core.model.SourceException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CopyMangaParserTest {
    private val parser = CopyMangaParser()

    @Test
    fun `list payload maps normalized manga with original cover`() {
        val (items, total) = parser.parseListItems(
            """
            {
              "code": 200,
              "message": "ok",
              "results": {
                "list": [
                  {
                    "name": "海贼王",
                    "path_word": "haizeiwang",
                    "cover": "https://sh.mangafunb.fun/h/haizeiwang/cover/1.jpg.328x422.jpg",
                    "author": [{"name": "尾田荣一郎"}],
                    "theme": [{"name": "冒险"}, {"name": "热血"}],
                    "brief": "一段海上冒险",
                    "status": {"value": 0, "display": "连载中"}
                  }
                ],
                "total": 1,
                "offset": 0
              }
            }
            """.trimIndent(),
        )

        assertEquals(1, total)
        assertEquals("haizeiwang", items.single().id)
        assertEquals("海贼王", items.single().title)
        assertEquals("尾田荣一郎", items.single().author)
        assertEquals(listOf("冒险", "热血"), items.single().tags)
        assertEquals("https://sh.mangafunb.fun/h/haizeiwang/cover/1.jpg", items.single().coverUrl)
    }

    @Test
    fun `detail payload resolves groups and metadata`() {
        val page = parser.parseDetail(
            """
            {
              "code": 200,
              "results": {
                "comic": {
                  "name": "海贼王",
                  "path_word": "haizeiwang",
                  "cover": "https://sh.mangafunb.fun/h/haizeiwang/cover/1.jpg.328x422.jpg",
                  "alias": "航海王",
                  "author": [{"name": "尾田荣一郎"}],
                  "theme": [{"name": "冒险"}],
                  "brief": "一段海上冒险",
                  "status": {"value": 0, "display": "连载中"}
                },
                "groups": {
                  "default": {"path_word": "default", "name": "默认"}
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals("海贼王", page.manga.title)
        assertEquals("航海王", page.manga.altTitle)
        assertEquals("一段海上冒险", page.manga.description)
        assertEquals(listOf("冒险"), page.manga.tags)
        assertEquals("default", page.groups.single().pathWord)
    }

    @Test
    fun `chapter payload maps uuid title and number`() {
        val group = CopyMangaGroup(pathWord = "default", name = "默认")
        val (chapters, total) = parser.parseChapters(
            """
            {
              "code": 200,
              "results": {
                "list": [
                  {
                    "uuid": "abc-123",
                    "name": "第12话 决战",
                    "comic_path_word": "haizeiwang",
                    "datetime_created": "2024-01-02"
                  }
                ],
                "total": 1,
                "limit": 500,
                "offset": 0
              }
            }
            """.trimIndent(),
            mangaId = "haizeiwang",
            group = group,
        )

        assertEquals(1, total)
        assertEquals("haizeiwang/abc-123", chapters.single().id)
        assertEquals("第12话 决战", chapters.single().title)
        assertEquals("12", chapters.single().number)
        assertEquals("第12话 决战", chapters.single().displayTitle)
    }

    @Test
    fun `web page payload decrypts image list`() {
        val key = "0123456789abcdef"
        val iv = "fedcba9876543210"
        val plain = """[{"url":"https://img.example/1.webp"},{"url":"https://img.example/2.webp"}]"""
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(), "AES"),
            IvParameterSpec(iv.toByteArray()),
        )
        val encrypted = cipher.doFinal(plain.toByteArray())
        val contentKey = iv + encrypted.joinToString("") { "%02x".format(it.toInt() and 0xff) }

        val pages = parser.parseWebPages(key, contentKey)

        assertEquals(
            listOf("https://img.example/1.webp", "https://img.example/2.webp"),
            pages.map { it.imageUrl },
        )
        assertTrue(pages.all { it.index >= 0 })
    }

    @Test
    fun `non-200 envelopes and missing payloads map to parse errors`() {
        val list = runCatching {
            parser.parseListItems("""{"code":500,"results":null}""")
        }.exceptionOrNull()
        assertTrue("expected Parse, was $list", list is SourceException.Parse)
        val detail = runCatching {
            parser.parseDetail("""{"code":500,"results":null}""")
        }.exceptionOrNull()
        assertTrue("expected Parse, was $detail", detail is SourceException.Parse)
        val pages = runCatching {
            parser.parsePages("""{"code":200,"results":null}""")
        }.exceptionOrNull()
        assertTrue("expected Parse, was $pages", pages is SourceException.Parse)
        val chapters = runCatching {
            parser.parseChapters(
                """{"code":200,"results":null}""",
                mangaId = "haizeiwang",
                group = CopyMangaGroup(pathWord = "default", name = "默认"),
            )
        }.exceptionOrNull()
        assertTrue("expected Parse, was $chapters", chapters is SourceException.Parse)
    }

    @Test
    fun `api page payload reorders shuffled contents by words`() {
        val pages = parser.parsePages(
            """
            {
              "code": 200,
              "results": {
                "chapter": {
                  "contents": [
                    {"url": "https://img.example/2.jpg"},
                    {"url": "https://img.example/0.jpg"},
                    {"url": "https://img.example/1.jpg"}
                  ],
                  "words": [2, 0, 1]
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals(
            listOf("https://img.example/0.jpg", "https://img.example/1.jpg", "https://img.example/2.jpg"),
            pages.map { it.imageUrl },
        )
        assertEquals(listOf(0, 1, 2), pages.map { it.index })

        val invalid = runCatching {
            parser.parsePages(
                """{"code":200,"results":{"chapter":{"contents":[{"url":"a"},{"url":"b"}],"words":[0,0]}}}""",
            )
        }.exceptionOrNull()
        assertTrue("expected Parse, was $invalid", invalid is SourceException.Parse)
    }

    @Test
    fun `api page payload maps contents`() {
        val pages = parser.parsePages(
            """
            {
              "code": 200,
              "results": {
                "chapter": {
                  "contents": [{"url": "https://img.example/1.jpg"}]
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals(listOf("https://img.example/1.jpg"), pages.map { it.imageUrl })
    }
}
