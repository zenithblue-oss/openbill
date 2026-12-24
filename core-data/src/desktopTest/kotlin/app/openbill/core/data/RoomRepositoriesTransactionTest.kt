package app.openbill.core.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.openbill.core.database.OpenBillDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class RoomRepositoriesTransactionTest {
    @Test
    fun failureInsideTransactionRollsBackEveryWrite(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<OpenBillDatabase>().setDriver(BundledSQLiteDriver()).build()
        val repos = db.roomRepositories()
        repos.firms.saveFirm(testFirm())
        assertFailsWith<IllegalStateException> {
            repos.transaction {
                repos.parties.saveParty(testParty("p1", addresses = emptyList()))
                error("boom")
            }
        }
        assertEquals(null, repos.parties.findParty("p1"))
        repos.transaction { repos.parties.saveParty(testParty("p2", addresses = emptyList())) }
        assertEquals("p2", repos.parties.findParty("p2")?.id)
        // The party's default export currency survives a save and load.
        repos.parties.saveParty(testParty("p3", addresses = emptyList()).copy(defaultCurrency = "USD"))
        assertEquals("USD", repos.parties.findParty("p3")?.defaultCurrency)
        assertFailsWith<IllegalArgumentException> { testParty("p4").copy(defaultCurrency = "INR") }
        db.close()
    }

    /** The outer transaction and a normal write take their locks in the same order, so neither waits forever. */
    @Test
    fun normalWriteDuringATransactionWaitsInsteadOfDeadlocking(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder<OpenBillDatabase>().setDriver(BundledSQLiteDriver()).build()
        val repos = db.roomRepositories()
        repos.firms.saveFirm(testFirm())
        withTimeout(10_000) {
            val inside = CompletableDeferred<Unit>()
            val outer = launch(Dispatchers.Default) {
                repos.transaction {
                    inside.complete(Unit)
                    delay(200) // lets the normal write below start and queue up
                    repos.parties.saveParty(testParty("p1", addresses = emptyList()))
                }
            }
            inside.await()
            repos.parties.saveParty(testParty("p2", addresses = emptyList()))
            outer.join()
        }
        assertEquals("p1", repos.parties.findParty("p1")?.id)
        assertEquals("p2", repos.parties.findParty("p2")?.id)
        db.close()
    }
}
