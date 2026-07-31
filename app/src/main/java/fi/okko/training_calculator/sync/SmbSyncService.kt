package fi.okko.training_calculator.sync

import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.DateFormat
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.hierynomus.msfscc.FileAttributes

enum class SyncFailureReason {
    AUTH,
    ACCESS_DENIED,
    DNS,
    TIMEOUT,
    UNREACHABLE,
    OTHER
}

data class ParsedSmbUrl(
    val username: String,
    val host: String,
    val shareName: String,
    val folderPath: String
)

data class SmbBackupImportItem(
    val fileName: String,
    val createdAtMillis: Long,
    val displayLabel: String
)

sealed class NetworkSyncResult {
    data class Success(
        val syncedAtMillis: Long,
        val remoteFileName: String
    ) : NetworkSyncResult()

    data class Failure(
        val reason: SyncFailureReason,
        val message: String
    ) : NetworkSyncResult()
}

class SmbSyncService(
    private val backupService: XmlBackupService
) {

    fun listBackupFilesForImport(
        username: String,
        host: String,
        folderName: String,
        password: String
    ): Result<List<SmbBackupImportItem>> = runCatching {
        val smbUrl = parseSmbUrl(
            buildSmbUrl(
                username = username.trim(),
                host = host.trim(),
                folderName = folderName.trim()
            )
        )

        SMBClient().use { client ->
            client.connect(smbUrl.host).use { connection ->
                val authContext = AuthenticationContext(smbUrl.username, password.toCharArray(), "")
                connection.authenticate(authContext).use { session ->
                    val share = session.connectShare(smbUrl.shareName) as? DiskShare
                        ?: throw IOException("Target SMB share is not a disk share.")
                    share.use {
                        if (smbUrl.folderPath.isNotBlank() && !share.folderExists(smbUrl.folderPath)) {
                            throw IOException("Remote folder does not exist: ${smbUrl.folderPath}")
                        }
                        val fileNames = listDirectory(share, smbUrl.folderPath)
                            .filter { entry ->
                                val name = entry.fileName
                                val isDirectory = (entry.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                                name != "." && name != ".." && !isDirectory
                            }
                            .map { it.fileName }
                        buildImportItemsFromFileNames(fileNames)
                    }
                }
            }
        }
    }

    fun downloadBackupFileBytes(
        username: String,
        host: String,
        folderName: String,
        password: String,
        fileName: String
    ): Result<ByteArray> = runCatching {
        require(isBackupFileName(fileName)) { "Unsupported backup file name: $fileName" }

        val smbUrl = parseSmbUrl(
            buildSmbUrl(
                username = username.trim(),
                host = host.trim(),
                folderName = folderName.trim()
            )
        )
        val remoteFilePath = if (smbUrl.folderPath.isBlank()) {
            fileName
        } else {
            "${smbUrl.folderPath}\\$fileName"
        }

        SMBClient().use { client ->
            client.connect(smbUrl.host).use { connection ->
                val authContext = AuthenticationContext(smbUrl.username, password.toCharArray(), "")
                connection.authenticate(authContext).use { session ->
                    val share = session.connectShare(smbUrl.shareName) as? DiskShare
                        ?: throw IOException("Target SMB share is not a disk share.")
                    share.use {
                        share.openFile(
                            remoteFilePath,
                            setOf(AccessMask.GENERIC_READ),
                            setOf(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                            setOf(SMB2ShareAccess.FILE_SHARE_READ),
                            SMB2CreateDisposition.FILE_OPEN,
                            setOf(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
                        ).use { smbFile ->
                            smbFile.inputStream.use { input ->
                                input.readBytes()
                            }
                        }
                    }
                }
            }
        }
    }

    fun syncBackupXml(
        username: String,
        host: String,
        folderName: String,
        password: String
    ): NetworkSyncResult {
        if (username.isBlank()) {
            return NetworkSyncResult.Failure(
                reason = SyncFailureReason.AUTH,
                message = "SMB username is required."
            )
        }
        if (folderName.isBlank()) {
            return NetworkSyncResult.Failure(
                reason = SyncFailureReason.OTHER,
                message = "SMB folder name is required."
            )
        }
        if (host.isBlank()) {
            return NetworkSyncResult.Failure(
                reason = SyncFailureReason.DNS,
                message = "SMB host is required."
            )
        }
        if (password.isBlank()) {
            return NetworkSyncResult.Failure(
                reason = SyncFailureReason.AUTH,
                message = "Sync password is required."
            )
        }

        val syncTimestamp = System.currentTimeMillis()
        val backupBytes = backupService.exportToBytes().getOrElse { error ->
            return NetworkSyncResult.Failure(
                reason = SyncFailureReason.OTHER,
                message = "XML export failed before sync: ${error.message ?: "Unknown error"}"
            )
        }

        val smbUrl = parseSmbUrl(
            buildSmbUrl(
                username = username.trim(),
                host = host.trim(),
                folderName = folderName.trim()
            )
        )
        val fileName = buildBackupFileName(syncTimestamp)
        val remoteFilePath = if (smbUrl.folderPath.isBlank()) {
            fileName
        } else {
            "${smbUrl.folderPath}\\$fileName"
        }

        return runCatching {
            SMBClient().use { client ->
                client.connect(smbUrl.host).use { connection ->
                    val authContext = AuthenticationContext(smbUrl.username, password.toCharArray(), "")
                    connection.authenticate(authContext).use { session ->
                        val share = session.connectShare(smbUrl.shareName) as? DiskShare
                            ?: throw IOException("Target SMB share is not a disk share.")
                        share.use {

                            if (smbUrl.folderPath.isNotBlank() && !share.folderExists(smbUrl.folderPath)) {
                                throw IOException("Remote folder does not exist: ${smbUrl.folderPath}")
                            }

                            share.openFile(
                                remoteFilePath,
                                setOf(AccessMask.GENERIC_WRITE),
                                setOf(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                                setOf(SMB2ShareAccess.FILE_SHARE_READ),
                                SMB2CreateDisposition.FILE_OVERWRITE_IF,
                                setOf(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)
                            ).use { smbFile ->
                                smbFile.outputStream.use { output ->
                                    output.write(backupBytes)
                                }
                            }

                            pruneOldBackups(share = share, smbUrl = smbUrl)
                        }
                    }
                }
            }
        }.fold(
            onSuccess = {
                NetworkSyncResult.Success(
                    syncedAtMillis = syncTimestamp,
                    remoteFileName = fileName
                )
            },
            onFailure = { error ->
                NetworkSyncResult.Failure(
                    reason = classifyFailure(error),
                    message = userMessage(error)
                )
            }
        )
    }

    private fun pruneOldBackups(share: DiskShare, smbUrl: ParsedSmbUrl) {
        val entries = listDirectory(share, smbUrl.folderPath)
            .filter { entry ->
                val name = entry.fileName
                val isDirectory = (entry.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                name != "." &&
                    name != ".." &&
                    !isDirectory &&
                    isBackupFileName(name)
            }
        val backupFileNames = entries.map { it.fileName }
        val filesToDelete = selectBackupsToDelete(backupFileNames)

        filesToDelete.forEach { fileName ->
            val remotePath = if (smbUrl.folderPath.isBlank()) {
                fileName
            } else {
                "${smbUrl.folderPath}\\$fileName"
            }
            runCatching { share.rm(remotePath) }
        }
    }

    private fun listDirectory(share: DiskShare, folderPath: String): List<FileIdBothDirectoryInformation> {
        return if (folderPath.isBlank()) {
            share.list("")
        } else {
            share.list(folderPath)
        }
    }

    private fun classifyFailure(error: Throwable): SyncFailureReason {
        val root = rootCause(error)
        val smbApiError = firstCauseOfType<SMBApiException>(error)
        val statusName = smbApiError?.status?.name.orEmpty()
        val fullMessage = sequenceOf(error.message, root.message).filterNotNull().joinToString(" | ")

        return when {
            root is UnknownHostException -> SyncFailureReason.DNS
            root is SocketTimeoutException || root is InterruptedIOException -> SyncFailureReason.TIMEOUT
            statusName.contains("ACCESS_DENIED", ignoreCase = true) -> SyncFailureReason.ACCESS_DENIED
            statusName.contains("LOGON", ignoreCase = true) -> SyncFailureReason.AUTH
            fullMessage.contains("access denied", ignoreCase = true) -> SyncFailureReason.ACCESS_DENIED
            fullMessage.contains("authentication", ignoreCase = true) ||
                fullMessage.contains("logon", ignoreCase = true) -> SyncFailureReason.AUTH
            fullMessage.contains("timed out", ignoreCase = true) ||
                fullMessage.contains("timeout", ignoreCase = true) -> SyncFailureReason.TIMEOUT
            error is TransportException || root is TransportException -> SyncFailureReason.UNREACHABLE
            fullMessage.contains("unable to connect", ignoreCase = true) ||
                fullMessage.contains("connection refused", ignoreCase = true) ||
                fullMessage.contains("network is unreachable", ignoreCase = true) -> SyncFailureReason.UNREACHABLE
            else -> SyncFailureReason.OTHER
        }
    }

    private fun userMessage(error: Throwable): String {
        return when (classifyFailure(error)) {
            SyncFailureReason.AUTH -> "Sync warning: authentication failed. Check SMB password."
            SyncFailureReason.ACCESS_DENIED -> "Sync warning: access denied for the SMB folder."
            SyncFailureReason.DNS -> "Sync warning: SMB host name could not be resolved."
            SyncFailureReason.TIMEOUT -> "Sync warning: SMB connection timed out."
            SyncFailureReason.UNREACHABLE -> "Sync warning: SMB folder is unreachable right now."
            SyncFailureReason.OTHER -> "Sync warning: ${error.message ?: "Unexpected SMB error."}"
        }
    }

    private fun rootCause(error: Throwable): Throwable {
        var current = error
        while (current.cause != null && current.cause !== current) {
            current = current.cause!!
        }
        return current
    }

    private inline fun <reified T : Throwable> firstCauseOfType(error: Throwable): T? {
        var current: Throwable? = error
        while (current != null) {
            if (current is T) return current
            current = current.cause
        }
        return null
    }

    companion object {
        const val DEFAULT_SMB_HOST = "kotinasse.local"
        private const val MAX_BACKUP_FILE_COUNT = 3
        private val BACKUP_FILE_REGEX = Regex("^training_tracker_backup_\\d{8}_\\d{6}\\.xml$")
        private const val BACKUP_TIMESTAMP_PATTERN = "yyyyMMdd_HHmmss"

        fun buildSmbUrl(username: String, host: String, folderName: String): String {
            val cleanUsername = username.trim()
            val cleanHost = host.trim()
            val cleanFolderName = folderName.trim().trim('/').replace('\\', '/')
            return "smb://$cleanUsername@$cleanHost/$cleanFolderName/"
        }

        fun parseSmbUrl(rawUrl: String): ParsedSmbUrl {
            require(rawUrl.startsWith("smb://")) { "Invalid SMB URL. Expected smb:// scheme." }
            val withoutScheme = rawUrl.removePrefix("smb://")
            val atIndex = withoutScheme.indexOf('@')
            require(atIndex > 0) { "Invalid SMB URL. Username must be between smb:// and @." }

            val username = withoutScheme.substring(0, atIndex)
            val hostAndPath = withoutScheme.substring(atIndex + 1)
            val slashIndex = hostAndPath.indexOf('/')
            require(slashIndex > 0) { "Invalid SMB URL. Missing share name." }

            val host = hostAndPath.substring(0, slashIndex)
            val pathWithoutHost = hostAndPath.substring(slashIndex + 1).trim('/').replace('/', '\\')
            val segments = pathWithoutHost.split('\\').filter { it.isNotBlank() }
            require(segments.isNotEmpty()) { "Invalid SMB URL. Missing share segment." }

            val shareName = segments.first()
            val folderPath = segments.drop(1).joinToString("\\")

            return ParsedSmbUrl(
                username = username,
                host = host,
                shareName = shareName,
                folderPath = folderPath
            )
        }

        fun isBackupFileName(fileName: String): Boolean = BACKUP_FILE_REGEX.matches(fileName)

        fun parseBackupTimestampMillis(fileName: String): Long? {
            if (!isBackupFileName(fileName)) return null
            val timestampPart = fileName
                .removePrefix("training_tracker_backup_")
                .removeSuffix(".xml")

            // Locale.US keeps filenames ASCII so they always match BACKUP_FILE_REGEX,
            // regardless of the device locale's digit script.
            val formatter = SimpleDateFormat(BACKUP_TIMESTAMP_PATTERN, Locale.US).apply {
                isLenient = false
            }
            return try {
                formatter.parse(timestampPart)?.time
            } catch (_: ParseException) {
                null
            }
        }

        fun buildImportItemsFromFileNames(fileNames: List<String>): List<SmbBackupImportItem> {
            val formatter = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM)
            val duplicateCounter = mutableMapOf<String, Int>()

            return fileNames
                .mapNotNull { fileName ->
                    parseBackupTimestampMillis(fileName)?.let { createdAt ->
                        fileName to createdAt
                    }
                }
                .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenByDescending { it.first })
                .map { (fileName, createdAt) ->
                    val baseLabel = formatter.format(Date(createdAt))
                    val index = (duplicateCounter[baseLabel] ?: 0) + 1
                    duplicateCounter[baseLabel] = index
                    val displayLabel = if (index == 1) baseLabel else "$baseLabel (#$index)"
                    SmbBackupImportItem(
                        fileName = fileName,
                        createdAtMillis = createdAt,
                        displayLabel = displayLabel
                    )
                }
        }

        fun buildBackupFileName(timeMillis: Long): String {
            val formatter = SimpleDateFormat(BACKUP_TIMESTAMP_PATTERN, Locale.US)
            val suffix = formatter.format(Date(timeMillis))
            return "training_tracker_backup_${suffix}.xml"
        }

        fun selectBackupsToDelete(
            fileNames: List<String>,
            maxBackupFileCount: Int = MAX_BACKUP_FILE_COUNT
        ): List<String> {
            return fileNames
                .filter(::isBackupFileName)
                .sortedDescending()
                .drop(maxBackupFileCount)
        }
    }
}






