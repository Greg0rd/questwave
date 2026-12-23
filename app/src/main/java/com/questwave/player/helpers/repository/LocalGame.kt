package com.questwave.player.helpers.repository

import android.content.Context
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.questwave.player.dto.stock.InnerGameData
import com.questwave.player.helpers.utils.FileUtil
import com.questwave.player.helpers.utils.FolderListing
import com.questwave.player.helpers.utils.XmlUtil
import java.util.*

class LocalGame {
    private val TAG = this.javaClass.simpleName
    private var context: Context? = null

    fun getGames(context: Context?, gamesDir: DocumentFile?): List<InnerGameData> {
        // Application context: this object lives in a ViewModel and must not hold an Activity.
        val app = context?.applicationContext
        this.context = app
        if (app == null || gamesDir == null) {
            return emptyList()
        }
        // Every name and type of a folder comes in one query: asking a DocumentFile costs a
        // query for each file, and sorting asked for the same names again and again.
        val listing = FolderListing(app)
        val gameDirs = try {
            sortedByName(listing.list(gamesDir).filter { it.isDirectory })
        } catch (e: RuntimeException) {
            Log.d(TAG, "Error: ", e)
            return emptyList()
        }
        val items = ArrayList<InnerGameData>()
        for (folder in gameDirs.map { readGameFolder(listing, it) }) {
            var item = null as InnerGameData?
            val info = getGameInfo(folder)
            if (info != null) {
                item = parseGameInfo(info)
            }
            if (item == null) {
                item = InnerGameData()
                item.id = folder.name
                item.title = folder.name
            }
            item.gameDir = folder.dir
            item.gameFiles = folder.gameFiles
            items.add(item)
        }
        return items
    }

    private fun readGameFolder(listing: FolderListing, dir: FolderListing.Entry): GameFolder {
        val gameFiles = ArrayList<DocumentFile>()
        var infoFile: DocumentFile? = null
        // One folder that cannot be read must not hide all the other games.
        try {
            for (entry in sortedByName(listing.list(dir.file))) {
                if (entry.name == GAME_INFO_FILENAME) infoFile = entry.file
                val lcName = entry.name.lowercase()
                if (lcName.endsWith(".qsp") || lcName.endsWith(".gam")) {
                    gameFiles.add(entry.file)
                }
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Cannot list the folder " + dir.name, e)
        }
        return GameFolder(dir.file, dir.name, gameFiles, infoFile)
    }

    /** The provider's order is arbitrary, so sort explicitly (sortedBy returns a new list). */
    private fun sortedByName(entries: List<FolderListing.Entry>): List<FolderListing.Entry> =
        entries.sortedBy { it.name.lowercase() }

    private fun getGameInfo(game: GameFolder): String? {
        val text = game.infoFile?.let { FileUtil.readFileAsString(context, it) }
        if (text.isNullOrEmpty()) {
            Log.w(TAG, "InnerGameData info file not found in " + game.name)
            return null
        }
        return text
    }

    private fun parseGameInfo(xml: String): InnerGameData? {
        return try {
            XmlUtil.xmlToGameInfo(xml)
        } catch (ex: Exception) {
            Log.e(TAG, "Failed to parse game info file", ex)
            null
        }
    }

    private class GameFolder(
        val dir: DocumentFile,
        val name: String,
        val gameFiles: List<DocumentFile>,
        val infoFile: DocumentFile?
    )

    companion object {
        private const val GAME_INFO_FILENAME = "gameStockInfo"
    }
}