package com.questwave.player.helpers.repository

import android.content.Context
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.questwave.player.dto.stock.InnerGameData
import com.questwave.player.helpers.utils.FileUtil
import com.questwave.player.helpers.utils.XmlUtil
import java.util.*

class LocalGame {
    private val TAG = this.javaClass.simpleName
    private var context: Context? = null

    fun getGames(context: Context?, gamesDir: DocumentFile?): List<InnerGameData> {
        // Application context: this object lives in a ViewModel and must not hold an Activity.
        this.context = context?.applicationContext
        if (gamesDir == null) {
            return emptyList()
        }
        val gameDirs = getGameDirectories(gamesDir)
        return if (gameDirs != null) {
            if (gameDirs.isEmpty()) {
                return emptyList()
            }
            val items = ArrayList<InnerGameData>()
            for (folder in getGameFolders(gameDirs)) {
                var item = null as InnerGameData?
                val info = getGameInfo(folder)
                if (info != null) {
                    item = parseGameInfo(info)
                }
                if (item == null) {
                    val name = folder.dir.name
                    item = InnerGameData()
                    item.id = name
                    item.title = name
                }
                item.gameDir = folder.dir
                item.gameFiles = folder.gameFiles
                items.add(item)
            }
            items
        } else {
            Log.d(TAG, "game dir is null")
            emptyList()
        }
    }

    private fun getGameDirectories(gamesDir: DocumentFile): ArrayList<DocumentFile>? {
        return try {
            val dirs = ArrayList<DocumentFile>()
            for (f in gamesDir.listFiles()) {
                if (f.isDirectory) {
                    dirs.add(f)
                }
            }
            dirs
        } catch (e: NullPointerException) {
            Log.d(TAG, "Error: ", e)
            null
        }
    }

    private fun getGameFolders(dirs: List<DocumentFile>): List<GameFolder> {
        val folders = ArrayList<GameFolder>()
        for (dir in sortedByName(dirs)) {
            val gameFiles = ArrayList<DocumentFile>()
            // One folder that cannot be read must not hide all the other games.
            try {
                for (file in sortedByName(dir.listFiles().asList())) {
                    val lcName = file.name?.lowercase() ?: continue
                    if (lcName.endsWith(".qsp") || lcName.endsWith(".gam")) {
                        gameFiles.add(file)
                    }
                }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Cannot list the folder " + dir.name, e)
            }
            folders.add(GameFolder(dir, gameFiles))
        }
        return folders
    }

    /** The provider's order is arbitrary, so sort explicitly (sortedBy returns a new list). */
    private fun sortedByName(files: List<DocumentFile>): List<DocumentFile> =
        if (files.size < 2) files else files.sortedBy { it.name.orEmpty().lowercase() }

    private fun getGameInfo(game: GameFolder): String? {
        val gameInfoFiles = FileUtil.findFileOrDirectory(game.dir, GAME_INFO_FILENAME)
        if (gameInfoFiles == null || gameInfoFiles.length() == 0L) {
            Log.w(TAG, "InnerGameData info file not found in " + game.dir.name)
            return null
        }
        return FileUtil.readFileAsString(context, gameInfoFiles)
    }

    private fun parseGameInfo(xml: String): InnerGameData? {
        return try {
            XmlUtil.xmlToObject(xml, InnerGameData::class.java)
        } catch (ex: Exception) {
            Log.e(TAG, "Failed to parse game info file", ex)
            null
        }
    }

    private class GameFolder(val dir: DocumentFile, val gameFiles: List<DocumentFile>)
    companion object {
        private const val GAME_INFO_FILENAME = "gameStockInfo"
    }
}