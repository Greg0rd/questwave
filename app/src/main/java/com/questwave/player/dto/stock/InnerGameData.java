package com.questwave.player.dto.stock;

import static com.questwave.player.helpers.utils.StringUtil.isNotEmpty;

import androidx.annotation.NonNull;
import androidx.documentfile.provider.DocumentFile;

import java.io.Serializable;
import java.util.List;
import java.util.Objects;

public class InnerGameData implements Serializable {
    public String id = "";
    public String author = "";
    public String portedBy = "";
    public String version = "";
    public String title = "";
    public String lang = "";
    public String player = "";
    public String icon = "";
    public String fileUrl = "";
    public String fileSize;
    public String fileExt = "";
    public String descUrl = "";
    public String pubDate = "";
    public String modDate = "";
    /** The QSP engine this game is played on ("qsp-5.9.5" or "qsp-5.7.0"); empty is the default. */
    public String engine = "";

    public DocumentFile gameDir;
    public List<DocumentFile> gameFiles;

    public InnerGameData() {
    }

    public InnerGameData(InnerGameData other) {
        id = other.id;
        author = other.author;
        portedBy = other.portedBy;
        version = other.version;
        title = other.title;
        lang = other.lang;
        player = other.player;
        icon = other.icon;
        fileUrl = other.fileUrl;
        fileSize = other.fileSize;
        fileExt = other.fileExt;
        descUrl = other.descUrl;
        pubDate = other.pubDate;
        modDate = other.modDate;
        engine = other.engine;
        gameDir = other.gameDir;
        gameFiles = other.gameFiles;
    }

    public String getFileSize() {
        return (fileSize != null) ? fileSize : "";
    }

    public boolean hasRemoteUrl() {
        if (fileUrl == null) return false;
        return isNotEmpty(fileUrl);
    }

    /** Tells installed games apart: two folders may hold games with the same id. */
    public String folderKey() {
        return gameDir == null ? null : gameDir.getUri().toString();
    }

    public boolean isInstalled() {
        return gameDir != null;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        var that = (InnerGameData) o;
        return Objects.equals(id, that.id)
                && Objects.equals(author, that.author)
                && Objects.equals(portedBy, that.portedBy)
                && Objects.equals(version, that.version)
                && Objects.equals(title, that.title)
                && Objects.equals(lang, that.lang)
                && Objects.equals(player, that.player)
                && Objects.equals(icon, that.icon)
                && Objects.equals(fileUrl, that.fileUrl)
                && Objects.equals(fileSize, that.fileSize)
                && Objects.equals(fileExt, that.fileExt)
                && Objects.equals(descUrl, that.descUrl)
                && Objects.equals(pubDate, that.pubDate)
                && Objects.equals(modDate, that.modDate)
                && Objects.equals(engine, that.engine);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id , author , portedBy , version , title , lang , player , icon , fileUrl , fileSize , fileExt , descUrl , pubDate , modDate , engine);
    }

    @NonNull
    @Override
    public String toString() {
        return "InnerGameData{" +
                "id='" + id + '\'' +
                ", author='" + author + '\'' +
                ", portedBy='" + portedBy + '\'' +
                ", version='" + version + '\'' +
                ", title='" + title + '\'' +
                ", lang='" + lang + '\'' +
                ", player='" + player + '\'' +
                ", icon='" + icon + '\'' +
                ", fileUrl='" + fileUrl + '\'' +
                ", fileSize='" + fileSize + '\'' +
                ", fileExt='" + fileExt + '\'' +
                ", descUrl='" + descUrl + '\'' +
                ", pubDate='" + pubDate + '\'' +
                ", modDate='" + modDate + '\'' +
                ", engine='" + engine + '\'' +
                ", gameDir=" + gameDir +
                ", gameFiles=" + gameFiles +
                '}';
    }
}
