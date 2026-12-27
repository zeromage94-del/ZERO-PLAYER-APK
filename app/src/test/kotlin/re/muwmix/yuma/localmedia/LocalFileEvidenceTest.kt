package re.muwmix.yuma.localmedia

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** What the documents provider answers for a file in the folder the user chose. */
class LocalFileEvidenceTest {
    private val file = "content://com.android.externalstorage.documents/tree/1234-ABCD%3AMusic/document/1234-ABCD%3AMusic%2Fa.flac"
    private val fileUri = mockk<Uri>()
    private val rootUri = mockk<Uri>()
    private val row = mockk<Cursor>(relaxed = true) { every { moveToFirst() } returns true }
    private val resolver = mockk<ContentResolver>()
    private val context =
        mockk<Context>(relaxed = true) {
            every { applicationContext } returns this@mockk
            every { contentResolver } returns resolver
        }

    @Before
    fun setUp() {
        mockkStatic(ContextCompat::class, Uri::class, DocumentsContract::class)
        every { ContextCompat.checkSelfPermission(any(), any()) } returns PackageManager.PERMISSION_DENIED
        every { Uri.parse(file) } returns fileUri
        every { DocumentsContract.isTreeUri(fileUri) } returns true
        every { DocumentsContract.getTreeDocumentId(fileUri) } returns "1234-ABCD:Music"
        every { DocumentsContract.buildDocumentUriUsingTree(fileUri, "1234-ABCD:Music") } returns rootUri
    }

    @After
    fun tearDown() = unmockkAll()

    private fun state(): FileState = LocalFileEvidence.collect(context).stateOf(file)

    @Test
    fun `a file deleted from the chosen folder is gone`() {
        every { resolver.query(fileUri, any(), any(), any(), any()) } throws
            IllegalArgumentException("Failed to determine if 1234-ABCD:Music/a.flac is child of 1234-ABCD:Music")
        every { resolver.query(rootUri, any(), any(), any(), any()) } returns row

        assertEquals(FileState.GONE, state())
    }

    @Test
    fun `a file of a card that is out is unknown`() {
        every { resolver.query(fileUri, any(), any(), any(), any()) } throws IllegalArgumentException("No root for 1234-ABCD")
        every { resolver.query(rootUri, any(), any(), any(), any()) } returns null

        assertEquals(FileState.UNKNOWN, state())
    }

    @Test
    fun `a folder whose permission was revoked is unknown`() {
        every { resolver.query(any(), any(), any(), any(), any()) } throws SecurityException("Permission Denial")

        assertEquals(FileState.UNKNOWN, state())
    }

    @Test
    fun `a file that answers is present`() {
        every { resolver.query(fileUri, any(), any(), any(), any()) } returns row

        assertEquals(FileState.PRESENT, state())
    }
}
