package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.model.groupByDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryRepositoryTest {
    private val dao = FakeMemoryDAO()
    private val repository = MemoryRepository(dao)
    private val assistant = "assistant"

    private suspend fun create(path: String, content: String): MemoryFile {
        val result = repository.writeFile(assistant, path, content, MemoryRepository.NEW_FILE_VERSION)
        return (result as MemoryWriteResult.Success).file!!
    }

    @Test
    fun `creating a file that already exists returns the current content`() = runBlocking {
        val file = create("/topics/food.md", "- [stated] Likes noodles\n")

        val result = repository.writeFile(assistant, "/topics/food.md", "other", MemoryRepository.NEW_FILE_VERSION)

        assertEquals(MemoryWriteResult.Conflict(file), result)
        assertEquals(file.content, repository.getFile(assistant, "/topics/food.md")?.content)
    }

    @Test
    fun `writing with a stale version is rejected and a fresh version succeeds`() = runBlocking {
        val first = create("/core.md", "- [stated] Lives in Shenzhen\n")
        val second = (repository.appendToFile(assistant, "/core.md", "- [stated] Works as a designer", first.version)
            as MemoryWriteResult.Success).file!!

        val stale = repository.appendToFile(assistant, "/core.md", "- [stated] Stale", first.version)
        assertEquals(MemoryWriteResult.Conflict(second), stale)

        val fresh = repository.writeFile(assistant, "/core.md", "rewritten", second.version)
        assertEquals("rewritten", (fresh as MemoryWriteResult.Success).file?.content)
    }

    @Test
    fun `editing a missing file reports that it does not exist`() = runBlocking {
        val result = repository.appendToFile(assistant, "/topics/none.md", "line", "abc")

        assertEquals(MemoryWriteResult.Conflict(null), result)
    }

    @Test
    fun `append adds a line break when the file does not end with one`() = runBlocking {
        val file = create("/topics/food.md", "- first")

        val result = repository.appendToFile(assistant, "/topics/food.md", "- second\n", file.version)

        assertEquals("- first\n- second\n", (result as MemoryWriteResult.Success).file?.content)
    }

    @Test
    fun `replacing a whole line with nothing removes the line`() = runBlocking {
        val file = create("/topics/food.md", "- keep one\n- forget me\n- keep two\n")

        val result = repository.replaceInFile(assistant, "/topics/food.md", "- forget me", "", file.version)

        assertEquals("- keep one\n- keep two\n", (result as MemoryWriteResult.Success).file?.content)
    }

    @Test
    fun `replacing part of a line keeps the rest of the line`() = runBlocking {
        val file = create("/topics/work.md", "- [stated] On the search team\n")

        val result = repository.replaceInFile(
            assistant,
            "/topics/work.md",
            "On the search team",
            "On the infra team (previously on search)",
            file.version,
        )

        assertEquals(
            "- [stated] On the infra team (previously on search)\n",
            (result as MemoryWriteResult.Success).file?.content,
        )
    }

    @Test
    fun `replace is rejected when old_str matches nothing or several places`() = runBlocking {
        val file = create("/topics/food.md", "- tea\n- tea\n")

        val several = repository.replaceInFile(assistant, "/topics/food.md", "- tea", "- coffee", file.version)
        val none = repository.replaceInFile(assistant, "/topics/food.md", "- milk", "- coffee", file.version)

        assertTrue(several is MemoryWriteResult.Rejected)
        assertTrue(none is MemoryWriteResult.Rejected)
        assertEquals(file.content, repository.getFile(assistant, "/topics/food.md")?.content)
    }

    @Test
    fun `delete checks the version and removes the file`() = runBlocking {
        val file = create("/people/mom.md", "- [stated] Lives in Chengdu\n")

        assertEquals(MemoryWriteResult.Conflict(file), repository.deleteFile(assistant, "/people/mom.md", "stale"))
        assertEquals(MemoryWriteResult.Success(null), repository.deleteFile(assistant, "/people/mom.md", file.version))
        assertNull(repository.getFile(assistant, "/people/mom.md"))
    }

    @Test
    fun `oversized content and invalid paths are rejected`() = runBlocking {
        val tooLarge = repository.writeFile(assistant, "/topics/big.md", "a".repeat(MemoryFile.MAX_BYTES + 1))
        val notMarkdown = repository.writeFile(assistant, "/topics/food.txt", "content")
        val traversal = repository.writeFile(assistant, "/topics/../core.md", "content")

        assertTrue(tooLarge is MemoryWriteResult.Rejected)
        assertTrue(notMarkdown is MemoryWriteResult.Rejected)
        assertTrue(traversal is MemoryWriteResult.Rejected)
        assertTrue(repository.getFiles(assistant).isEmpty())
    }

    @Test
    fun `an oversized file can shrink but not grow`() = runBlocking {
        // 迁移直接写库，不经过大小检查
        val lines = List(MemoryFile.MAX_BYTES / 1000 + 10) { "- [stated] Fact $it ${"x".repeat(1000)}\n" }
        dao.upsertFile(MemoryFileEntity(assistant, "/core.md", lines.joinToString(""), updatedAt = 0))
        val file = repository.getFile(assistant, "/core.md")!!

        val append = repository.appendToFile(assistant, "/core.md", "- [stated] More", file.version)
        assertTrue(append is MemoryWriteResult.Rejected)

        val trimmed = lines.drop(1).joinToString("")
        val removed = repository.replaceInFile(assistant, "/core.md", lines.first().trimEnd(), "", file.version)
        assertEquals(trimmed, (removed as MemoryWriteResult.Success).file?.content)
        assertTrue(trimmed.toByteArray().size > MemoryFile.MAX_BYTES)

        // 用户在编辑页删掉一部分后保存，同样走 writeFile
        val edited = lines.drop(2).joinToString("")
        val saved = repository.writeFile(assistant, "/core.md", edited)
        assertEquals(edited, (saved as MemoryWriteResult.Success).file?.content)
    }

    @Test
    fun `paths without a leading slash are normalized`() = runBlocking {
        create("topics/food.md", "content")

        assertEquals(listOf("/topics/food.md"), repository.getFiles(assistant).map { it.path })
        assertEquals("content", repository.getFile(assistant, "topics/food.md")?.content)
    }

    @Test
    fun `memory stores are isolated and can be copied`() = runBlocking {
        create("/core.md", "- [stated] Name is Lin\n")

        assertTrue(repository.getFiles("other").isEmpty())
        repository.copyFiles(assistant, "other")
        assertEquals("- [stated] Name is Lin\n", repository.getFile("other", "/core.md")?.content)

        repository.deleteFilesOfAssistant(assistant)
        assertTrue(repository.getFiles(assistant).isEmpty())
        assertEquals(1, repository.getFiles("other").size)
    }

    @Test
    fun `legacy pinned paths alias cleanly to core and state without creating duplicates`() = runBlocking {
        val core = create("/core.md", "- [stated] Name is Lin\n")
        assertEquals(core.content, repository.getFile(assistant, "/profile.md")?.content)

        val conflictNew = repository.writeFile(assistant, "/profile.md", "dup", MemoryRepository.NEW_FILE_VERSION)
        assertEquals(MemoryWriteResult.Conflict(core), conflictNew)

        val appended = repository.appendToFile(assistant, "/profile.md", "- [stated] Added via alias", core.version)
        assertEquals("/core.md", (appended as MemoryWriteResult.Success).file?.path)
        assertEquals(1, repository.getFiles(assistant).size)

        // 未迁移的旧库只有 /profile.md 时，按 /core.md 也能读到并就地更新
        dao.upsertFile(MemoryFileEntity("legacy", "/profile.md", "- [stated] Old profile\n", updatedAt = 0))
        val legacyRead = repository.getFile("legacy", "/core.md")!!
        assertEquals("/profile.md", legacyRead.path)
        val updatedLegacy = repository.appendToFile("legacy", "/core.md", "- [stated] Updated\n", legacyRead.version)
        assertEquals("/profile.md", (updatedLegacy as MemoryWriteResult.Success).file?.path)
    }

    @Test
    fun `import merges files by path and keeps the rest`() = runBlocking {
        create("/profile.md", "old profile")
        create("/topics/food.md", "same")
        create("/topics/books.md", "only local")
        val unchangedBefore = repository.getFile(assistant, "/topics/food.md")

        val result = repository.importFiles(
            assistant,
            listOf(
                MemoryFile("/profile.md", "new profile", updatedAt = 1000),
                MemoryFile("/topics/food.md", "same", updatedAt = 1000),
                MemoryFile("people/mom.md", "added", updatedAt = 0),
                MemoryFile("/topics/../escape.md", "bad path", updatedAt = 1000),
                MemoryFile("/topics/huge.md", "a".repeat(MemoryRepository.MAX_IMPORT_BYTES + 1), updatedAt = 1000),
            ),
        )

        assertEquals(MemoryImportResult(added = 1, updated = 1, unchanged = 1, skipped = 2), result)
        val files = repository.getFiles(assistant).associateBy { it.path }
        assertEquals(setOf("/profile.md", "/topics/food.md", "/topics/books.md", "/people/mom.md"), files.keys)
        assertEquals(MemoryFile("/profile.md", "new profile", 1000), files["/profile.md"])
        assertEquals(unchangedBefore, files["/topics/food.md"])
        assertEquals("only local", files["/topics/books.md"]?.content)
        // 没有有效时间的按导入时间算
        assertTrue(files.getValue("/people/mom.md").updatedAt > 1000)
    }

    @Test
    fun `import keeps files that exceed the write limit`() = runBlocking {
        val content = "a".repeat(MemoryFile.MAX_BYTES + 1)

        val result = repository.importFiles(assistant, listOf(MemoryFile("/profile.md", content, updatedAt = 1000)))

        assertEquals(MemoryImportResult(added = 1, updated = 0, unchanged = 0, skipped = 0), result)
        assertEquals(content, repository.getFile(assistant, "/profile.md")?.content)
    }

    @Test
    fun `import maps legacy pinned paths onto existing core and state without duplicates`() = runBlocking {
        create("/core.md", "old core")
        create("/state.md", "old state")

        val result = repository.importFiles(
            assistant,
            listOf(
                MemoryFile("/profile.md", "new core", updatedAt = 1000),
                MemoryFile("/preferences.md", "new state", updatedAt = 1000),
            ),
        )

        assertEquals(MemoryImportResult(added = 0, updated = 2, unchanged = 0, skipped = 0), result)
        val files = repository.getFiles(assistant).associateBy { it.path }
        assertEquals(setOf("/core.md", "/state.md"), files.keys)
        assertEquals("new core", files["/core.md"]?.content)
        assertEquals("new state", files["/state.md"]?.content)
    }

    @Test
    fun `description and aliases come from the frontmatter`() = runBlocking {
        val file = create(
            "/people/mom.md",
            """
                ---
                name: mom
                description: The user's mother and her move to Chengdu
                aliases: [妈妈, mother]
                ---

                - [stated] Lives in Chengdu
            """.trimIndent(),
        )

        assertEquals("The user's mother and her move to Chengdu", file.description)
        assertEquals(listOf("妈妈", "mother"), file.aliases)
    }

    @Test
    fun `files are grouped by directory with core and state first`() = runBlocking {
        listOf(
            "/people/mom.md",
            "/topics/food.md",
            "/work/notes.md",
            "/state.md",
            "/areas/house-hunt.md",
            "/core.md",
            "/topics/books.md",
        ).forEach { create(it, "content") }

        val groups = repository.getFiles(assistant).groupByDirectory()

        assertEquals(
            listOf(
                "/" to listOf("core", "state"),
                "/topics" to listOf("books", "food"),
                "/areas" to listOf("house-hunt"),
                "/people" to listOf("mom"),
                "/work" to listOf("notes"),
            ),
            groups.map { (directory, files) -> directory to files.map { it.name } },
        )
    }

    @Test
    fun `titles are derived from the file name`() = runBlocking {
        assertEquals("Frontend Tooling", create("/topics/frontend-tooling.md", "content").title)
        assertEquals("Core", create("/core.md", "content").title)
        assertEquals("妈妈", create("/people/妈妈.md", "content").title)
    }

    @Test
    fun `a title in the frontmatter takes precedence over the file name`() = runBlocking {
        val food = create("/topics/food.md", "---\nname: food\ntitle: 饮食\n---\n\n- [stated] Likes noodles\n")
        assertEquals("饮食", food.title)
        assertEquals("Books", create("/topics/books.md", "---\nname: books\ntitle: \"\"\n---\n").title)
    }

    @Test
    fun `the stated marker is hidden from the displayed body`() = runBlocking {
        val file = create(
            "/topics/work.md",
            """
                ---
                name: work
                ---

                ## Work

                - [stated] On the infra team (previously on search)
                - [Stated] Works with [[alex]]
                - A line without the marker
            """.trimIndent(),
        )

        assertEquals(
            """
                ## Work

                - On the infra team (previously on search)
                - Works with [[alex]]
                - A line without the marker
            """.trimIndent(),
            file.displayBody.trim(),
        )
    }
}
