package io.github.makeforge.clapi.core.storage.git

import io.github.makeforge.clapi.core.storage.opencollection.fileExists
import io.github.makeforge.clapi.core.storage.opencollection.getDefaultStorageBaseDirectory
import io.github.makeforge.clapi.core.storage.opencollection.readTextFile

class GitRepositoryManager(
    val executor: GitCliExecutor = createDefaultGitCliExecutor(),
    val baseStorageDir: String = getDefaultStorageBaseDirectory(),
) {
    private val registeredCollectionsByRepoId = mutableMapOf<String, MutableSet<String>>()
    private val collectionFolderToDisplayName = mutableMapOf<String, String>()

    fun registerCollection(remoteUrl: String, collectionName: String, branch: String = "main"): GitRepositoryClone {
        val repoId = deriveRepoId(remoteUrl)
        val set = registeredCollectionsByRepoId.getOrPut(repoId) { LinkedHashSet() }
        set.add(collectionName)
        collectionFolderToDisplayName[sanitizeCollectionName(collectionName)] = collectionName
        return GitRepositoryClone(
            repoId = repoId,
            remoteUrl = remoteUrl,
            workingDirectory = getRepositoryDirectory(remoteUrl),
            activeBranch = branch,
            registeredCollections = set.toSet(),
        )
    }

    fun getRegisteredCollections(remoteUrl: String): Set<String> =
        registeredCollectionsByRepoId[deriveRepoId(remoteUrl)]?.toSet() ?: emptySet()

    fun resolveDisplayCollectionName(folderName: String): String =
        collectionFolderToDisplayName[folderName] ?: folderName

    fun groupChangesByCollection(status: CollectionGitStatus): Map<String, List<GitFileChange>> =
        status.changes.groupBy { it.collectionName }
    fun deriveRepoId(remoteUrl: String): String {
        val sanitized = remoteUrl.lowercase().trim()
            .replace("https://", "")
            .replace("http://", "")
            .replace("git@", "")
            .replace(":", "_")
            .replace("/", "_")
            .replace(".git", "")
            .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        val hash = remoteUrl.trim().hashCode().toUInt().toString(16)
        val prefix = sanitized.take(30).ifBlank { "repo" }
        return "${prefix}_$hash"
    }

    fun sanitizeCollectionName(name: String): String =
        sanitizeResourceName(name, defaultName = "collection")

    fun sanitizeResourceName(name: String, defaultName: String = "resource"): String {
        val slug = name.trim().replace(Regex("[^a-zA-Z0-9_.-]"), "_")
        return slug.ifBlank { defaultName }
    }

    fun getRepositoryDirectory(remoteUrl: String): String {
        val repoId = deriveRepoId(remoteUrl)
        return "$baseStorageDir/$repoId"
    }

    fun getCollectionDirectory(remoteUrl: String, collectionName: String): String {
        val repoDir = getRepositoryDirectory(remoteUrl)
        val colDir = sanitizeCollectionName(collectionName)
        val repoId = deriveRepoId(remoteUrl)
        registeredCollectionsByRepoId.getOrPut(repoId) { LinkedHashSet() }.add(collectionName)
        collectionFolderToDisplayName[colDir] = collectionName
        return "$repoDir/$colDir"
    }

    fun registerMockServer(remoteUrl: String, mockServerName: String, branch: String = "main"): GitRepositoryClone {
        val repoId = deriveRepoId(remoteUrl)
        val set = registeredCollectionsByRepoId.getOrPut(repoId) { LinkedHashSet() }
        set.add(mockServerName)
        collectionFolderToDisplayName[sanitizeResourceName(mockServerName, defaultName = "mock_server")] = mockServerName
        return GitRepositoryClone(
            repoId = repoId,
            remoteUrl = remoteUrl,
            workingDirectory = getRepositoryDirectory(remoteUrl),
            activeBranch = branch,
            registeredCollections = set.toSet(),
        )
    }

    fun getMockServerDirectory(remoteUrl: String, mockServerName: String): String {
        val repoDir = getRepositoryDirectory(remoteUrl)
        val mockDir = sanitizeResourceName(mockServerName, defaultName = "mock_server")
        val repoId = deriveRepoId(remoteUrl)
        registeredCollectionsByRepoId.getOrPut(repoId) { LinkedHashSet() }.add(mockServerName)
        collectionFolderToDisplayName[mockDir] = mockServerName
        return "$repoDir/$mockDir"
    }

    suspend fun ensureClonedOrCheckedOut(
        remoteUrl: String,
        branch: String = "main",
        collectionName: String? = null,
    ): GitRepositoryClone {
        if (!collectionName.isNullOrBlank()) {
            registerCollection(remoteUrl, collectionName, branch)
        }
        val repoDir = getRepositoryDirectory(remoteUrl)
        val repoId = deriveRepoId(remoteUrl)

        val isGitRepo = fileExists("$repoDir/.git")
        if (!isGitRepo) {
            val cloneResult = executor.execute(
                workingDir = baseStorageDir,
                args = listOf("clone", "--branch", branch, remoteUrl, repoDir),
            )
            if (!cloneResult.isSuccess) {
                val fallbackClone = executor.execute(
                    workingDir = baseStorageDir,
                    args = listOf("clone", remoteUrl, repoDir),
                )
                if (!fallbackClone.isSuccess) {
                    val stderr = if (fallbackClone.stderr.isNotBlank()) fallbackClone.stderr else cloneResult.stderr
                    when {
                        stderr.contains("Permission denied", ignoreCase = true) ||
                        stderr.contains("authentication", ignoreCase = true) ->
                            throw GitAuthException("Authentication failed while cloning repository: $stderr")
                        stderr.contains("Repository not found", ignoreCase = true) ||
                        stderr.contains("Could not resolve host", ignoreCase = true) ->
                            throw GitRemoteNotFoundException("Remote repository not found or unreachable: $stderr")
                        else ->
                            throw GitExecutionException(
                                exitCode = fallbackClone.exitCode,
                                stdout = fallbackClone.stdout,
                                stderr = stderr,
                                message = "Failed to clone repository: $stderr",
                            )
                    }
                }
                val checkoutResult = executor.execute(
                    workingDir = repoDir,
                    args = listOf("checkout", "-B", branch),
                )
                if (!checkoutResult.isSuccess) {
                    throw GitExecutionException(
                        exitCode = checkoutResult.exitCode,
                        stdout = checkoutResult.stdout,
                        stderr = checkoutResult.stderr,
                        message = "Failed to checkout branch $branch: ${checkoutResult.stderr}",
                    )
                }
            }
        } else {
            val checkoutResult = executor.execute(
                workingDir = repoDir,
                args = listOf("checkout", branch),
            )
            if (!checkoutResult.isSuccess) {
                executor.execute(
                    workingDir = repoDir,
                    args = listOf("checkout", "-B", branch),
                )
            }
        }

        return GitRepositoryClone(
            repoId = repoId,
            remoteUrl = remoteUrl,
            workingDirectory = repoDir,
            activeBranch = branch,
            registeredCollections = getRegisteredCollections(remoteUrl),
        )
    }

    suspend fun checkStatus(repoDir: String): CollectionGitStatus {
        if (!fileExists("$repoDir/.git")) {
            return CollectionGitStatus(isClean = true)
        }

        val branchResult = executor.execute(
            workingDir = repoDir,
            args = listOf("rev-parse", "--abbrev-ref", "HEAD"),
        )
        val branch = if (branchResult.isSuccess && branchResult.stdout.trim().isNotBlank()) {
            branchResult.stdout.trim()
        } else {
            val symResult = executor.execute(
                workingDir = repoDir,
                args = listOf("symbolic-ref", "--short", "HEAD"),
            )
            if (symResult.isSuccess && symResult.stdout.trim().isNotBlank()) symResult.stdout.trim() else "main"
        }

        val statusResult = executor.execute(
            workingDir = repoDir,
            args = listOf("status", "--porcelain=v1", "-uall"),
        )

        if (!statusResult.isSuccess) {
            return CollectionGitStatus(
                branch = branch,
                isClean = false,
                lastError = statusResult.stderr,
            )
        }

        val rawLines = statusResult.stdout.lines().filter { it.isNotBlank() }
        val numstatByPath = computeNumstatByPath(repoDir)
        var hasConflicts = false
        val changes = rawLines.mapNotNull { line ->
            if (line.length < 3) return@mapNotNull null
            val code = line.substring(0, 2)
            val filePath = line.substring(3).trim().removeSurrounding("\"")
            val kind = when {
                code in listOf("UU", "AA", "DD", "AU", "UD", "UA", "DU") -> {
                    hasConflicts = true
                    GitChangeKind.CONFLICTED
                }
                code.contains("M") -> GitChangeKind.MODIFIED
                code.contains("A") || code == "??" -> GitChangeKind.ADDED
                code.contains("D") -> GitChangeKind.DELETED
                else -> GitChangeKind.MODIFIED
            }
            val (additions, deletions) = numstatByPath[filePath] ?: if (kind == GitChangeKind.ADDED || kind == GitChangeKind.UNTRACKED) {
                countWorkingTreeFileLines(repoDir, filePath) to 0
            } else {
                0 to 0
            }
            val collectionName = filePath.substringBefore('/').substringBefore('\\')
            GitFileChange(
                relativePath = filePath,
                collectionName = collectionName,
                changeKind = kind,
                additions = additions,
                deletions = deletions,
            )
        }

        val (aheadCount, behindCount) = computeAheadBehind(repoDir, branch)

        return CollectionGitStatus(
            branch = branch,
            isClean = changes.isEmpty(),
            hasConflicts = hasConflicts,
            changes = changes,
            aheadCount = aheadCount,
            behindCount = behindCount,
        )
    }

    private suspend fun computeNumstatByPath(repoDir: String): Map<String, Pair<Int, Int>> {
        fun parseNumstat(stdout: String, target: MutableMap<String, Pair<Int, Int>>) {
            stdout.lines().forEach { line ->
                if (line.isBlank()) return@forEach
                val parts = line.split('\t')
                if (parts.size < 3) return@forEach
                val add = parts[0].trim().toIntOrNull() ?: 0
                val del = parts[1].trim().toIntOrNull() ?: 0
                val path = parts[2].trim().removeSurrounding("\"")
                if (path.isNotBlank()) {
                    val prev = target[path]
                    target[path] = if (prev == null) add to del else (prev.first + add) to (prev.second + del)
                }
            }
        }

        val headResult = executor.execute(
            workingDir = repoDir,
            args = listOf("diff", "--numstat", "HEAD"),
        )
        if (headResult.isSuccess) {
            val map = mutableMapOf<String, Pair<Int, Int>>()
            parseNumstat(headResult.stdout, map)
            return map
        }

        // Unborn HEAD (no commits yet): combine staged and unstaged numstat
        val map = mutableMapOf<String, Pair<Int, Int>>()
        val cachedResult = executor.execute(
            workingDir = repoDir,
            args = listOf("diff", "--numstat", "--cached"),
        )
        if (cachedResult.isSuccess) parseNumstat(cachedResult.stdout, map)
        val unstagedResult = executor.execute(
            workingDir = repoDir,
            args = listOf("diff", "--numstat"),
        )
        if (unstagedResult.isSuccess) parseNumstat(unstagedResult.stdout, map)
        return map
    }

    private fun countWorkingTreeFileLines(repoDir: String, relativePath: String): Int {
        val fullPath = "$repoDir/$relativePath"
        if (!fileExists(fullPath)) return 0
        return runCatching {
            val content = readTextFile(fullPath)
            if (content.isEmpty()) 0
            else content.removeSuffix("\n").removeSuffix("\r").lines().size
        }.getOrDefault(0)
    }

    private suspend fun computeAheadBehind(repoDir: String, branch: String): Pair<Int, Int> {
        fun parseLeftRight(stdout: String): Pair<Int, Int>? {
            val parts = stdout.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.size < 2) return null
            val behind = parts[0].toIntOrNull() ?: return null
            val ahead = parts[1].toIntOrNull() ?: return null
            return ahead to behind
        }

        val upstreamResult = executor.execute(
            workingDir = repoDir,
            args = listOf("rev-list", "--left-right", "--count", "@{u}...HEAD"),
        )
        if (upstreamResult.isSuccess) {
            parseLeftRight(upstreamResult.stdout)?.let { return it }
        }

        if (branch.isNotBlank() && branch != "HEAD") {
            val remoteRefResult = executor.execute(
                workingDir = repoDir,
                args = listOf("rev-list", "--left-right", "--count", "refs/remotes/origin/$branch...HEAD"),
            )
            if (remoteRefResult.isSuccess) {
                parseLeftRight(remoteRefResult.stdout)?.let { return it }
            }
        }

        // Unborn remote / no upstream ref yet: count all local commits on HEAD as pending push
        val localCountResult = executor.execute(
            workingDir = repoDir,
            args = listOf("rev-list", "--count", "HEAD"),
        )
        if (localCountResult.isSuccess) {
            val count = localCountResult.stdout.trim().toIntOrNull() ?: 0
            return count to 0
        }

        return 0 to 0
    }

    suspend fun getFileDiff(
        repoDir: String,
        relativePath: String,
        changeKind: GitChangeKind = GitChangeKind.MODIFIED,
    ): String {
        val cleanPath = relativePath.trim().removeSurrounding("\"")
        if (cleanPath.isBlank()) return "No textual diff available."

        suspend fun runDiff(vararg args: String): String? {
            val res = executor.execute(workingDir = repoDir, args = args.toList())
            return res.stdout.takeIf { res.isSuccess && it.isNotBlank() }
        }

        if (changeKind == GitChangeKind.UNTRACKED || changeKind == GitChangeKind.ADDED) {
            runDiff("diff", "HEAD", "--", cleanPath)?.let { return it }
            runDiff("diff", "--cached", "--", cleanPath)?.let { return it }

            val fullPath = "$repoDir/$cleanPath"
            if (fileExists(fullPath)) {
                return runCatching {
                    val content = readTextFile(fullPath)
                    val lines = content.lines()
                    val maxLines = 2000
                    val displayed = if (lines.size > maxLines) lines.take(maxLines) else lines
                    buildString {
                        appendLine("--- /dev/null")
                        appendLine("+++ b/$cleanPath")
                        appendLine("@@ -0,0 +1,${lines.size} @@")
                        displayed.forEach { line -> appendLine("+$line") }
                        if (lines.size > maxLines) {
                            appendLine("... (truncated, ${lines.size - maxLines} more lines)")
                        }
                    }.trimEnd()
                }.getOrElse { "Unable to read file diff: ${it.message}" }
            }
            return "No textual diff available."
        }

        runDiff("diff", "HEAD", "--", cleanPath)?.let { return it }
        runDiff("diff", "--", cleanPath)?.let { return it }
        runDiff("diff", "--cached", "--", cleanPath)?.let { return it }
        return "No textual diff available."
    }

    suspend fun commit(repoDir: String, message: String): GitCommandResult {
        if (message.isBlank()) {
            throw IllegalArgumentException("Commit message cannot be blank")
        }
        val addResult = executor.execute(
            workingDir = repoDir,
            args = listOf("add", "-A"),
        )
        if (!addResult.isSuccess) {
            return addResult
        }
        val commitResult = executor.execute(
            workingDir = repoDir,
            args = listOf("commit", "-m", message),
        )
        if (commitResult.exitCode == 1 &&
            (commitResult.stdout.contains("nothing to commit", ignoreCase = true) ||
             commitResult.stderr.contains("nothing to commit", ignoreCase = true))
        ) {
            return GitCommandResult(exitCode = 0, stdout = commitResult.stdout, stderr = commitResult.stderr)
        }
        return commitResult
    }

    suspend fun push(repoDir: String, branch: String): GitCommandResult {
        val pushResult = executor.execute(
            workingDir = repoDir,
            args = listOf("push", "-u", "origin", branch),
        )
        if (!pushResult.isSuccess && (pushResult.stderr.contains("no upstream", ignoreCase = true) || pushResult.stderr.contains("set-upstream", ignoreCase = true))) {
            return executor.execute(
                workingDir = repoDir,
                args = listOf("push", "--set-upstream", "origin", branch),
            )
        }
        return pushResult
    }

    suspend fun pull(repoDir: String, branch: String): GitCommandResult {
        val pullResult = executor.execute(
            workingDir = repoDir,
            args = listOf("pull", "--no-rebase", "origin", branch),
        )
        if (!pullResult.isSuccess) {
            val combined = pullResult.stdout + "\n" + pullResult.stderr
            if (combined.contains("CONFLICT", ignoreCase = true) ||
                combined.contains("Merge conflict", ignoreCase = true) ||
                combined.contains("Automatic merge failed", ignoreCase = true)
            ) {
                val status = checkStatus(repoDir)
                val conflictedFiles = status.changes
                    .filter { it.changeKind == GitChangeKind.CONFLICTED }
                    .map { it.relativePath }
                throw GitConflictException(
                    message = "Merge conflicts encountered during pull: ${pullResult.stderr}",
                    conflictedFiles = conflictedFiles,
                )
            }
        }
        return pullResult
    }
}
