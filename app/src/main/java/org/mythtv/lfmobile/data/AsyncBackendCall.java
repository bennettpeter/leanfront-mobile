package org.mythtv.lfmobile.data;

import android.annotation.SuppressLint;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;
import android.os.Handler;
import android.util.Log;

import androidx.annotation.Nullable;

import org.mythtv.lfmobile.MainActivityModel;
import org.mythtv.lfmobile.MyApplication;
import org.mythtv.lfmobile.ui.schedule.RecordRule;
import org.mythtv.lfmobile.ui.videolist.VideoListModel;
import org.xmlpull.v1.XmlPullParserException;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URLEncoder;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Call;
import okhttp3.Request;
import okhttp3.Response;

// For testing that leanfront works with MythTV 29 or 30
// GetLastPlayPos -> GetLastPlayPosxxxx
// SetLastPlayPos -> SetLastPlayPosxxxx
// GetStreamInfo -> GetStreamInfoxxxx

@SuppressWarnings({"CharsetObjectCanBeUsed", "SpellCheckingInspection"})
public class AsyncBackendCall implements Runnable {

    public interface OnBackendCallListener {
        void onPostExecute(AsyncBackendCall taskRunner);
    }

    public ArrayList<Video> videos = new ArrayList<>();
    public HashMap<String,Object> args = new HashMap<>();
    public Object response;
    // Specifies whether the return must be on the main thread.
    public boolean mainThread = true;
    public int id;
    private final ArrayList<XmlNode> xmlResults = new ArrayList<>();
    private Integer[] inTasks;
    private int[] tasks;
    private final OnBackendCallListener listener;
    private final static ExecutorService executor = Executors.newCachedThreadPool();
    private static final String TAG = "lfm";
    private static final String CLASS = "AsyncBackendCall";
    private final Handler handler = new Handler(Looper.getMainLooper());


    public AsyncBackendCall(@Nullable OnBackendCallListener listener) {
        this.listener = listener;
    }


    public int[] getTasks() {
        return tasks;
    }

    public ArrayList<XmlNode> getXmlResults() {
        return xmlResults;
    }

    public XmlNode getXmlResult() {
        if (!xmlResults.isEmpty())
            return xmlResults.get(0);
        else
            return null;
    }

    public void execute(Integer... tasks) {
        this.inTasks = tasks;
        executor.submit(this);
    }


    @Override
    public void run() {
        if (XmlNode.isSetupNotDone())
            return;
        try {
            if (XmlNode.getIpAndPort(null) == null)
                return;
        } catch (IOException | XmlPullParserException e) {
            Log.e(TAG, CLASS + " Exception ", e);
            return;
        }
        try {
            runTasks();
        } catch (Throwable e) {
            Log.e(TAG, CLASS + " Exception ", e);
        } finally {
            if (listener != null) {
                if (mainThread) {
                    handler.post(() -> listener.onPostExecute(this));
                }
                else
                    listener.onPostExecute(this);
            }
        }
    }

    @SuppressWarnings({"BusyWait", "DataFlowIssue"})
    @SuppressLint("SimpleDateFormat")
    private void runTasks() {
       tasks = new int[inTasks.length];
        int videoIndex = 0;
        int taskIndex = -1;
        Video video = null;

        for (; ; ) {
            boolean allowRerecord = false;
            // If there is a rowAdapter, take each video in the adapter and run
            // all tasks on it.
            taskIndex++;
            if (taskIndex >= tasks.length) {
                if (videos.isEmpty())
                    break;
                taskIndex = 0;
                videoIndex++;
            }
            if (!videos.isEmpty()) {
                if (videoIndex >= videos.size())
                    break;
                video = videos.get(videoIndex);
            }
            boolean isRecording = false;
            if (video != null)
                isRecording = (video.rectype == VideoContract.VideoEntry.RECTYPE_RECORDING);

            int task = inTasks[taskIndex];
            tasks[taskIndex] = task;
            XmlNode xmlResult = null;
            boolean watched = false;
            switch (task) {
                case Action.GET_BOOKMARK:
                    //Response is long[2], bookmark and posbookmark
                    try {
                        response = fetchLastPlayPos(video);
                    } catch (IOException | XmlPullParserException e) {
                        response = new long[]{-1,-1};
                                    Log.e(TAG, CLASS + " Exception ", e);
                    }
                    break;
                case Action.REMOVE_BOOKMARK:
                case Action.REMOVE_LASTPLAYPOS:
                    args.put("BOOKMARK", 0L);
                    args.put("POSBOOKMARK", 0L);
                case Action.SET_BOOKMARK:
                case Action.SET_LASTPLAYPOS:
                    long bookmark = (Long)args.get("BOOKMARK");
                    long posBookmark = (Long)args.get("POSBOOKMARK");
                    try {
                        xmlResult = updateLastPlayPos(video, bookmark, posBookmark);
                    } catch (IOException | XmlPullParserException e) {
                        Log.e(TAG, CLASS + " Exception ", e);
                    }
                    break;
                case Action.GET_STREAM_INFO:
                    try {
                        String urlString = XmlNode.mythApiUrl(video.hostname,
                                "/Video/GetStreamInfo?StorageGroup="
                                    + video.storageGroup
                                    + "&FileName="
                                    + URLEncoder.encode(video.filename, "UTF-8"));
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (IOException | XmlPullParserException e) {
                        Log.e(TAG, CLASS + " Exception ", e);
                    }
                    break;
                case Action.SET_WATCHED:
                    watched = true;
                case Action.SET_UNWATCHED:
                    // This handles both set watched and set unwatched,
                    try {
                        int type;
                        String urlString;
                        if (isRecording) {
                            // set recording watched
                            urlString = XmlNode.mythApiUrl(video.hostname,
                                    "/Dvr/UpdateRecordedWatchedStatus?RecordedId="
                                            + video.recordedid + "&Watched=" + watched);
                            type = VideoContract.VideoEntry.RECTYPE_RECORDING;
                        }
                        else {
                            // set video watched
                            urlString = XmlNode.mythApiUrl(video.hostname,
                                    "/Video/UpdateVideoWatchedStatus?Id="
                                            + video.recordedid + "&Watched=" + watched);
                            type = VideoContract.VideoEntry.RECTYPE_VIDEO;
                        }
                        xmlResult = XmlNode.fetch(urlString, "POST");
                        VideoListModel.getInstance().startFetch(type, video.recordedid, null);
                    } catch (IOException | XmlPullParserException e) {
                        Log.e(TAG, CLASS + " Exception ", e);
                    }
                    break;
                case Action.DELETE_AND_RERECORD:
                    allowRerecord = true;
                case Action.DELETE:
                    // Delete recording
                    // If already deleted do not delete again.
                    if (!isRecording || "Deleted".equals(video.recGroup) || "LiveTV".equals(video.recGroup))
                        break;
                    try {
                        String urlString = XmlNode.mythApiUrl(null,
                                "/Dvr/GetRecorded?RecordedId="
                                        + video.recordedid);
                        xmlResult = XmlNode.fetch(urlString, null);
                        String recGroup = xmlResult.getString(new String[] {"Recording","RecGroup"});
                        if (recGroup == null || "Deleted".equals(recGroup)  || "LiveTV".equals(video.recGroup))
                            break;
                        urlString = XmlNode.mythApiUrl(video.hostname,
                                "/Dvr/DeleteRecording?RecordedId="
                                        + video.recordedid
                                        + "&AllowRerecord=" + allowRerecord);
                        xmlResult = XmlNode.fetch(urlString, "POST");
                        try {
                            Thread.sleep(1000);
                        } catch (InterruptedException ignored) {
                        }
                        VideoListModel.getInstance().startFetch(VideoContract.VideoEntry.RECTYPE_RECORDING,
                                video.recordedid, null);
                    } catch (IOException | XmlPullParserException e) {
                        Log.e(TAG, CLASS + " Exception ", e);
                    }
                    break;

                case Action.DELETE_VIDEO:
                    if (video.rectype != VideoContract.VideoEntry.RECTYPE_VIDEO)
                        break;
                    try {
                        String urlString = XmlNode.mythApiUrl(video.hostname,
                                "/Video/RemoveVideoFromDB?Id="
                                        + video.recordedid
                                        + "&RemoveFile=true");
                        xmlResult = XmlNode.fetch(urlString, "POST");
                        if (xmlResult != null && "true".equals(xmlResult.getString())) {
                            Context context = MyApplication.getAppContext();
                            if (context != null) {
                                VideoDbHelper dbh = VideoDbHelper.getInstance();
                                SQLiteDatabase db = dbh.getWritableDatabase();
                                if (db != null) {
                                    // delete entry from video table
                                    String where = VideoContract.VideoEntry.COLUMN_RECTYPE + " = ? AND "
                                            + VideoContract.VideoEntry.COLUMN_RECORDEDID + " = ? ";
                                    String[] selectionArgs = {
                                            Integer.toString(VideoContract.VideoEntry.RECTYPE_VIDEO),
                                            video.recordedid};
                                    db.delete(VideoContract.VideoEntry.TABLE_NAME, where, selectionArgs);
                                }
                            }
                        }
                    } catch (IOException | XmlPullParserException e) {
                        Log.e(TAG, CLASS + " Exception ", e);
                    }
                    break;

                case Action.UNDELETE:
                    // UnDelete recording
                    if (!isRecording)
                        break;
                    try {
                        String urlString = XmlNode.mythApiUrl(video.hostname,
                                "/Dvr/UnDeleteRecording?RecordedId="
                                        + video.recordedid);
                        xmlResult = XmlNode.fetch(urlString, "POST");
                        try {
                            Thread.sleep(1000);
                        } catch (InterruptedException ignored) {
                        }
                        VideoListModel.getInstance().startFetch(VideoContract.VideoEntry.RECTYPE_RECORDING,
                                video.recordedid, null);
                    } catch (IOException | XmlPullParserException e) {
                        Log.e(TAG, CLASS + " Exception ", e);
                    }
                    break;
                case Action.ALLOW_RERECORD:
                    if (!isRecording)
                        break;
                    try {
                        String urlString = XmlNode.mythApiUrl(video.hostname,
                                "/Dvr/AllowReRecord?RecordedId="
                                        + video.recordedid);
                        xmlResult = XmlNode.fetch(urlString, "POST");
                    } catch (IOException | XmlPullParserException e) {
                        Log.e(TAG, CLASS + " Exception ", e);
                    }
                    break;
                case Action.REMOVE_RECENT:
                    // Gets the data repository in write mode
                    VideoDbHelper dbh = VideoDbHelper.getInstance();
                    SQLiteDatabase db = dbh.getWritableDatabase();
                    if (db == null)
                        break;
                    // Create a new map of values, where column names are the keys
                    ContentValues values = new ContentValues();
                    values.put(VideoContract.StatusEntry.COLUMN_SHOW_RECENT, 0);

                    // First try an update
                    String selection = VideoContract.StatusEntry.COLUMN_VIDEO_URL_PATH + " = ?";
                    String[] selectionArgs = {video.videoUrlPath};

                    db.update(
                            VideoContract.StatusEntry.TABLE_NAME,
                            values,
                            selection,
                            selectionArgs);

                    VideoListModel.getInstance().refresh();
                    break;
                case Action.COMMBREAK_LOAD: {
                    // params is commBreakTable
                    CommBreakTable commBreakTable = (CommBreakTable) args.get("COMMBREAKTABLE");
                    if (commBreakTable.entries.length > 0)
                        break;
                    String urlMethod;
                    if (isRecording)
                        urlMethod = "/Dvr/GetRecordedCommBreak?RecordedId=";
                    else
                        urlMethod = "/Video/GetVideoCommBreak?Id=";
                    try {
                        String urlString = XmlNode.mythApiUrl(null,
                                urlMethod
                                        + video.recordedid
                                        + "&OffsetType=Duration&IncludeFps=true");
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (IOException | XmlPullParserException e) {
                        Log.w(TAG, CLASS + " " + e);
                        Log.e(TAG, CLASS + " Exception ", e);
                        break;
                    }
                    if (commBreakTable != null)
                        commBreakTable.load(xmlResult);
                    if (commBreakTable.entries.length > 0) {
                        commBreakTable.offSetType = CommBreakTable.OFFSET_DURATION;
                        break;
                    }
                    // If Duration failed, try Frame. This could happen if there is no
                    // seek table
                    try {
                        String urlString = XmlNode.mythApiUrl(null,
                                urlMethod
                                        + video.recordedid
                                        + "&IncludeFps=true");
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (IOException | XmlPullParserException e) {
                        Log.w(TAG, CLASS + " " + e);
                        break;
                    }
                    if (commBreakTable != null)
                        commBreakTable.load(xmlResult);
                    if (commBreakTable.entries.length > 0)
                        commBreakTable.offSetType = CommBreakTable.OFFSET_FRAME;
                    break;
                }

                case Action.CUTLIST_LOAD: {
                    // params is commBreakTable
                    CommBreakTable commBreakTable = (CommBreakTable) args.get("COMMBREAKTABLE");

                    if (commBreakTable.entries.length > 0)
                        break;

                    String urlMethod;
                    if (isRecording)
                        urlMethod = "/Dvr/GetRecordedCutList?RecordedId=";
                    else
                        urlMethod = "/Video/GetVideoCutList?Id=";
                    try {
                        String urlString = XmlNode.mythApiUrl(null,
                                urlMethod
                                        + video.recordedid
                                        + "&OffsetType=Duration&IncludeFps=true");
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (IOException | XmlPullParserException e) {
                        Log.w(TAG, CLASS + " " + e);
                        break;
                    }
                    if (commBreakTable != null)
                        commBreakTable.load(xmlResult);
                    if (commBreakTable.entries.length > 0) {
                        commBreakTable.offSetType = CommBreakTable.OFFSET_DURATION;
                        break;
                    }
                    // If Duration failed, try Frame. This could happen if there is no
                    // seek table
                    try {
                        String urlString = XmlNode.mythApiUrl(null,
                                urlMethod
                                        + video.recordedid
                                        + "&IncludeFps=true");
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (IOException | XmlPullParserException e) {
                        Log.w(TAG, CLASS + " " + e);
                        break;
                    }
                    if (commBreakTable != null)
                        commBreakTable.load(xmlResult);
                    if (commBreakTable.entries.length > 0)
                        commBreakTable.offSetType = CommBreakTable.OFFSET_FRAME;
                    break;
                }
                case Action.GETUPCOMINGLIST:
                    try {
                        boolean showAll = false;
                        Boolean param = (Boolean) args.get("SHOWALL");
                        if (param != null)
                            showAll = param;
                        String urlString = XmlNode.mythApiUrl(null,
                                "/Dvr/GetUpcomingList?ShowAll=" + showAll);
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception In GETUPCOMINGLIST ", e);
                    }
                    break;
                case Action.DVR_WSDL:
                    try {
                        String url = XmlNode.mythApiUrl(null,
                                "/Dvr/wsdl");
                        xmlResult = XmlNode.fetch(url, null);
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception getting Dvr wsdl.", e);
                    }
                    break;
                case Action.BACKEND_INFO:
                {
                    String urlString = null;
                    BackendCache bCache = BackendCache.getInstance();
                    try {
                        urlString = XmlNode.mythApiUrl(null,
                                "/Status/GetStatus");
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception Getting backend Info.", e);
                    }
                    if (xmlResult != null) {
                        String version = xmlResult.getAttribute("version");
                        if (version != null) {
                            int period = version.indexOf('.');
                            if (period > 0) {
                                bCache.mythTvVersion = Integer.parseInt(version.substring(0, period));
                                if (bCache.mythTvVersion == 0 && period == 1)
                                    // For versions like 0.24
                                    bCache.mythTvVersion = Integer.parseInt(version.substring(2,4));
                            }
                        }
                        String dateStr = xmlResult.getAttribute("ISODate");
                        if (dateStr != null) {
                            SimpleDateFormat dbFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'Z");
                            try {
                                Date backendTime = dbFormat.parse(dateStr + "+0000");
                                bCache.mTimeAdjustment = backendTime.getTime() - System.currentTimeMillis();
                                Log.i(TAG, CLASS + " Time difference " + bCache.mTimeAdjustment + " milliseconds");
                            } catch (ParseException e) {
                                Log.e(TAG, CLASS + " Exception getting backend time " + urlString, e);
                            }
                        }
                    }
                    // Find if we support the LastPlayPos API's
                    long tResult = 0;
                    XmlNode testNode = null;
                    try {
                        urlString = XmlNode.mythApiUrl(null,
                                "/Dvr/GetLastPlayPos?RecordedId=-1");
                        testNode = XmlNode.fetch(urlString, null);
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception in GetLastPlayPos. " + e);
                        tResult = 0;
                    }
                    if (testNode != null) {
                        try {
                            tResult = Long.parseLong(testNode.getString());
                        } catch (NumberFormatException e) {
                            Log.e(TAG, CLASS + " Exception ", e);
                            tResult = 0;
                        }
                    }
                    bCache.supportLastPlayPos = (tResult == -1);
                    Log.i(TAG, CLASS + " Last Play Position Support:" + bCache.supportLastPlayPos);
                    break;
                    }
                case Action.GET_HOSTNAME:
                    try {
                        String urlString = XmlNode.mythApiUrl(null,
                                "/Myth/GetHostName");
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception in Myth/GetHostName.", e);
                    }
                    break;
                case Action.TESTURL:
                    // params: URL, ID
                    // ** Fall through to next case **
                case Action.FILELENGTH: {
                    // params:
                    // PRIORLENG
                    //   -1 or null to bypass check for changing
                    //   0 or a value to check for changing
                    long priorLength = -1;
                    int xmlRespCode = 0;
                    int id = -1;
                    Integer idObject = (Integer) args.get("ID");
                    if (idObject != null)
                        id = idObject;
                    Long param = (Long) args.get("PRIORLENG");
                    if (param != null)
                        priorLength = param;
                    String urlString = (String) args.get("URL");
                    if (urlString == null)
                        urlString = video.videoUrl;
                    long fileLength = -1;
                    for (int counter = 0; counter < 5; counter++) {
                        if (task == Action.FILELENGTH) {
                            try {
                                // pause 1 second between attempts
                                Thread.sleep(1000);
                            } catch (InterruptedException ignored) {
                            }
                        }
                        Response response = null;
                        try {
                            Request.Builder builder = new Request.Builder()
                                    .url(urlString);
                            builder.header("Cache-Control", "no-cache");
                            builder.header("Accept-Encoding", "identity");
                            String auth = BackendCache.getInstance().authorization;
                            if (auth != null && !auth.isEmpty())
                                builder.header("Authorization", auth);
                            builder.head();
                            Log.i(TAG, CLASS + " URL: " + urlString);
                            Request request = builder.build();
                            response = null;
                            try {
                                Call call = MyApplication.fileLengthHttpClient.newCall(request);
                                response = call.execute();
                                xmlRespCode = response.code();
                                Log.d(TAG, CLASS + " Response: " + xmlRespCode
                                        + " " + response.message());
                            } catch (Exception ignored) {
                                // Sometimes there is a ProtocolException in the urlConnection.getResponseCode
                                // Ignore the error so that we can continue
                            }
                            if (response == null || xmlRespCode < 200 || xmlRespCode > 299)
                                throw new IOException("Http error:" + xmlRespCode);
                            fileLength = 0;
                            String strContentLeng = response.header("Content-Length");
                            if (strContentLeng == null) {
                                Log.e(TAG, CLASS + " FileLength failure. Content-Length null ");
                                // try again
                                continue;
                            } else {
                                fileLength = Long.parseLong(strContentLeng);
                            }
                            if (fileLength == -1)
                                Log.e(TAG, CLASS + " FileLength failure. strContentLeng: " + strContentLeng);
                            if (priorLength == -1 || fileLength > priorLength)
                                break;
                        } catch (Exception e) {
                            if (task == Action.FILELENGTH) {
                                Log.e(TAG, CLASS + " Exception getting file length.", e);
                            }
                            break;
                        } finally {
                            if (response != null)
                                response.close();
                        }
                    }
                    if (task == Action.FILELENGTH)
                        response = fileLength;
                    else
                        response = new Integer[]{id, xmlRespCode};
                    break;
                }
                case Action.GUIDE: {
                    try {
                        int groupId = (Integer)args.get("CHANGROUPID");
                        Date startTime = (Date)args.get("STARTTIME");
                        Date endTime = (Date)args.get("ENDTIME");
                        SimpleDateFormat sdfUTC = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'");
                        sdfUTC.setTimeZone(TimeZone.getTimeZone("UTC"));
                        String urlString = XmlNode.mythApiUrl(null,
                                "/Guide/GetProgramGuide?ChannelGroupId=" + groupId
                                        + "&StartTime="
                                        + URLEncoder.encode(sdfUTC.format(startTime), "UTF-8")
                                        + "&EndTime=" + URLEncoder.encode(sdfUTC.format(endTime), "UTF-8")
                                        + "&Details=true");
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception Getting Guide.", e);
                    }
                    break;
                }

                case Action.CHAN_GROUPS: {
                    try {
                        String urlString = XmlNode.mythApiUrl(null,
                                "/Guide/GetChannelGroupList?IncludeEmpty=false");
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception Getting Channel Groups.", e);
                    }
                    break;
                }

                case Action.SEARCHGUIDE_TITLE: {
                    try {
                        String titleFilter = (String)args.get("TITLEFILTER");
                        String urlString = XmlNode.mythApiUrl(null,
                                "/Guide/GetProgramList?Sort=starttime&count=100&Details=true&TitleFilter="
                                        + URLEncoder.encode(titleFilter, "UTF-8"));
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception Getting Guide.", e);
                    }
                    break;
                }

                case Action.GETPROGRAMDETAILS: {
                    try {
                        int chanId = (Integer) args.get("CHANID");
                        Date startTime = (Date) args.get("STARTTIME");
                        SimpleDateFormat sdfUTC = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'");
                        sdfUTC.setTimeZone(TimeZone.getTimeZone("UTC"));
                        String urlString = XmlNode.mythApiUrl(null,
                                "/Guide/GetProgramDetails?ChanId=" + chanId
                                        + "&StartTime=" + URLEncoder.encode(sdfUTC.format(startTime), "UTF-8"));
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception Getting Program Details.", e);
                    }
                    break;
                }

                case Action.FORGETHISTORY:
                    try {
                        RecordRule  recordRule = (RecordRule) args.get("RECORDRULE");
                        if (BackendCache.getInstance().canForgetHistory) {
                            SimpleDateFormat sdfUTC = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
                            sdfUTC.setTimeZone(TimeZone.getTimeZone("UTC"));
                            String urlBuilder = XmlNode.mythApiUrl(null,
                                    "/Dvr/AllowReRecord") +
                                    "?ChanId=" + recordRule.chanId +
                                    "&StartTime=" + URLEncoder.encode(sdfUTC.format(recordRule.startTime), "UTF-8");
                            xmlResult = XmlNode.fetch(urlBuilder, "POST");
                        }
                    } catch (IOException | XmlPullParserException e) {
                        Log.e(TAG, CLASS + " Exception ", e);
                    }
                    break;

                case Action.ADDDONTRECORDSCHEDULE:
                    try {
                        RecordRule  recordRule = (RecordRule) args.get("RECORDRULE");
                        SimpleDateFormat sdfUTC = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
                        sdfUTC.setTimeZone(TimeZone.getTimeZone("UTC"));
                        String urlBuilder = XmlNode.mythApiUrl(null,
                                "/Dvr/AddDontRecordSchedule") +
                                "?ChanId=" + recordRule.chanId +
                                "&StartTime=" + URLEncoder.encode(sdfUTC.format(recordRule.startTime), "UTF-8") +
                                "&NeverRecord=" + true;
                        xmlResult = XmlNode.fetch(urlBuilder, "POST");
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception in Add Dont Record Schedule.", e);
                    }
                    break;

                case Action.DELETERECRULE:
                    try {
                        RecordRule  recordRule = (RecordRule) args.get("RECORDRULE");
                        if (recordRule.recordId > 0) {
                            String url = XmlNode.mythApiUrl(null,
                                    "/Dvr/RemoveRecordSchedule?RecordId=" + recordRule.recordId);
                            xmlResult = XmlNode.fetch(url, "POST");
                        }
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception removing Record Schedule.", e);
                    }
                    break;

                case Action.ADD_OR_UPDATERECRULE:
                    try {
                        RecordRule recordRule = (RecordRule) args.get("RECORDRULE");
                        SimpleDateFormat sdfUTC = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
                        sdfUTC.setTimeZone(TimeZone.getTimeZone("UTC"));
                        String baseURL;
                        if (recordRule.recordId == 0)
                            baseURL = "/Dvr/AddRecordSchedule?";
                        else
                            baseURL = "/Dvr/UpdateRecordSchedule?RecordId="
                                    + recordRule.recordId + "&";
                        String urlBuilder = XmlNode.mythApiUrl(null,
                                baseURL) + getString(recordRule);
                        xmlResult = XmlNode.safeFetch(urlBuilder, "POST");
                        String result = xmlResult.getString();
                        if (result != null && recordRule.recordId == 0) { // if a new rule is being created
                            Log.i(TAG, CLASS + " Recording scheduled, RecordId:" + result);
                            recordRule.recordId = Integer.parseInt(result);
                        }
                        Exception e = xmlResult.getException();
                        if (e != null)
                            Log.e(TAG, CLASS + " APIException Updating Record Schedule.", e);
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception Updating Record Schedule.", e);
                    }
                    // If this is a Live TV session it will be followed by Video.ACTION_WAIT_RECORDING
                    // to wait for it to be ready for playing
                    break;

                case Action.VIDEO_WSDL:
                    try {
                        String url = XmlNode.mythApiUrl(null,
                                "/Video/wsdl");
                        xmlResult = XmlNode.fetch(url, null);
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception getting Video wsdl.", e);
                    }
                    break;

                case Action.DUMMY:
                    break;

                case Action.GET_UUID:
                    try {
                        String urlString = XmlNode.mythApiUrl(null,
                                "/Myth/GetSetting?HostName=_GLOBAL_&Key=SystemUUID");
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (IOException | XmlPullParserException e) {
                        Log.e(TAG, CLASS + " Exception ", e);
                        break;
                    }
                    String uuid = null;
                    if (xmlResult != null)
                        uuid = xmlResult.getString();
                    if (uuid == null) {
                        uuid = UUID.randomUUID().toString();
                        try {
                            String urlString = XmlNode.mythApiUrl(null,
                                    "/Myth/PutSetting?HostName=_GLOBAL_&Key=SystemUUID&Value="
                                            + uuid);
                            xmlResult = XmlNode.fetch(urlString, "POST");
                        } catch (IOException | XmlPullParserException e) {
                            Log.e(TAG, CLASS + " Exception ", e);
                            break;
                        }
                        try {
                            String urlString = XmlNode.mythApiUrl(null,
                                    "/Myth/GetSetting?HostName=_GLOBAL_&Key=SystemUUID");
                            xmlResult = XmlNode.fetch(urlString, null);
                        } catch (IOException | XmlPullParserException e) {
                            Log.e(TAG, CLASS + " Exception ", e);
                            break;
                        }
                    }
                    if (xmlResult != null) {
                        uuid = xmlResult.getString();
                        SharedPreferences.Editor editor = Settings.getEditor();
                        Settings.putString(editor,"pref_uuid", uuid);
                        editor.commit();
                    }
                    break;

                default:
                    String method = null;
                    switch (task) {
                        case Action.GETPLAYGROUPLIST:
                            method = "GetPlayGroupList";
                            break;
                        case Action.GETRECGROUPLIST:
                            method = "GetRecGroupList";
                            break;
                        case Action.GETRECSTORAGEGROUPLIST:
                            method = "GetRecStorageGroupList";
                            break;
                        case Action.GETINPUTLIST:
                            method = "GetInputList";
                            break;
                        case Action.GETRECORDSCHEDULELIST:
                            method = "GetRecordScheduleList";
                            break;
                        case Action.GETRECRULEFILTERLIST:
                            method = "GetRecRuleFilterList";
                            break;
                    }
                    if (method == null)
                        break;
                    try {
                        String urlString = XmlNode.mythApiUrl(null,
                                "/Dvr/" + method);
                        xmlResult = XmlNode.fetch(urlString, null);
                    } catch (Exception e) {
                        Log.e(TAG, CLASS + " Exception In " + method, e);
                    }
                    break;
            }
            xmlResults.add(xmlResult);
        }
    }

    // method: GetSavedBookmark or GetLastPlayPos
    // Return array has bookmark and posbookmark or lastplaypos values
    private long[] fetchLastPlayPos(Video video) throws XmlPullParserException, IOException {
        boolean isRecording = (video.rectype == VideoContract.VideoEntry.RECTYPE_RECORDING);
        String urlString;
        XmlNode bkmrkData;
        long[] retValue = {0, -1};
        String method;
        if (BackendCache.getInstance().supportLastPlayPos)
            method = "GetLastPlayPos";
        else
            method = "GetSavedBookmark";
        if (isRecording) {
            urlString = XmlNode.mythApiUrl(video.hostname,
                    "/Dvr/" + method + "?OffsetType=duration&RecordedId="
                            + video.recordedid);
            bkmrkData = XmlNode.safeFetch(urlString, null);
            try {
                retValue[0] = Long.parseLong(bkmrkData.getString());
            } catch (NumberFormatException e) {
                Exception e2 = bkmrkData.getException();
                if (BackendCache.getInstance().supportLastPlayPos && e2 instanceof FileNotFoundException) {
                    BackendCache.getInstance().supportLastPlayPos = false;
                    Log.w(TAG,"AsyncBakendCall.fetchLastPlayPos failed will use bookmarks instead");
                    return fetchLastPlayPos(video);
                }
                Log.e(TAG, CLASS + " Exception ", e);
                retValue[0] = -1;
            }
            // sanity check bookmark - between 0 and 24 hrs.
            // note -1 means a bookmark but no seek table
            // older version of service returns garbage value when there is
            // no seek table.
            if (retValue[0] > 24 * 60 * 60 * 1000 || retValue[0] < 0)
                retValue[0] = -1;
        }
        if (retValue[0] == -1 || !isRecording) {
            // look for a position bookmark (for recording with no seek table)
            if (isRecording)
                urlString = XmlNode.mythApiUrl(video.hostname,
                        "/Dvr/" + method + "?OffsetType=frame&RecordedId="
                                + video.recordedid);
            else
                urlString = XmlNode.mythApiUrl(video.hostname,
                        "/Video/" + method + "?Id="
                                + video.recordedid);
            bkmrkData = XmlNode.safeFetch(urlString, null);
            try {
                retValue[1] = Long.parseLong(bkmrkData.getString());
            } catch (NumberFormatException e) {
                Log.e(TAG, CLASS + " Exception ", e);
                retValue[1] = -1;
            }
        }
        return retValue;
    }

    // method: SetSavedBookmark or SetLastPlayPos
    // array has bookmark and posbookmark
    // Return object contains true if successful
    private XmlNode updateLastPlayPos(Video video, long mark, long pos)
            throws XmlPullParserException, IOException {
        boolean isRecording = (video.rectype == VideoContract.VideoEntry.RECTYPE_RECORDING);
        String urlString;
        XmlNode xmlResult = null;
        boolean found = false;
        String method;
        if (BackendCache.getInstance().supportLastPlayPos)
            method = "SetLastPlayPos";
        else
            method = "SetSavedBookmark";

        // store a mythtv bookmark
        if (isRecording) {
            urlString = XmlNode.mythApiUrl(video.hostname,
                    "/Dvr/"+method+"?OffsetType=duration&RecordedId="
                            + video.recordedid + "&Offset=" + mark);
            xmlResult = XmlNode.safeFetch(urlString, "POST");
            String result = xmlResult.getString();
            if ("true".equals(result))
                found = true;
        }
        if (!found && pos >= 0) {
            // store a mythtv position bookmark (in case there is no seek table)
            if (isRecording)
                urlString = XmlNode.mythApiUrl(video.hostname,
                        "/Dvr/"+method+"?RecordedId="
                                + video.recordedid + "&Offset=" + pos);
            else
                urlString = XmlNode.mythApiUrl(video.hostname,
                        "/Video/"+method+"?Id="
                                + video.recordedid + "&Offset=" + pos);
            xmlResult = XmlNode.safeFetch(urlString, "POST");
        }

        // local bookmarks are not supported in this version
        long localBkmark = 0;

        // Update last used
        // Gets the data repository in write mode
        VideoDbHelper dbh = VideoDbHelper.getInstance();
        SQLiteDatabase db = dbh.getWritableDatabase();
        if (db == null)
            return null;

        // Create a new map of values, where column names are the keys
        ContentValues values = new ContentValues();
        values.put(VideoContract.StatusEntry.COLUMN_LAST_USED, System.currentTimeMillis());
        values.put(VideoContract.StatusEntry.COLUMN_BOOKMARK, localBkmark);
        values.put(VideoContract.StatusEntry.COLUMN_SHOW_RECENT, 1);

        String selection = VideoContract.StatusEntry.COLUMN_VIDEO_URL_PATH + " = ?";
        String[] selectionArgs = {video.videoUrlPath};

        int sqlCount = db.update(
                VideoContract.StatusEntry.TABLE_NAME,
                values,
                selection,
                selectionArgs);

        if (sqlCount == 0) {
            // Try an insert instead
            values.put(VideoContract.StatusEntry.COLUMN_VIDEO_URL_PATH, video.videoUrlPath);
            // Insert the new row, returning the primary key value of the new row
            db.insert(VideoContract.StatusEntry.TABLE_NAME,
                    null, values);
        }
        if ("true".equals(Settings.getString("pref_share_recents")))
            MainActivityModel.getInstance().fbUpdateFromDB(video.videoUrlPath);

        return xmlResult;
    }

    public static String nvl(String value) {
        if (value == null)
            return "";
        return value;
    }

    public static String getString(RecordRule recordRule) {
        StringBuilder urlBuilder = new StringBuilder();
        @SuppressLint("SimpleDateFormat")
        SimpleDateFormat sdfUTC = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'");
        sdfUTC.setTimeZone(TimeZone.getTimeZone("UTC"));
        try {
            urlBuilder.append("Title=").append(URLEncoder.encode(nvl(recordRule.title), "UTF-8"))
                    .append("&Subtitle=").append(URLEncoder.encode(nvl(recordRule.subtitle), "UTF-8"))
                    .append("&Description=").append(URLEncoder.encode(nvl(recordRule.description), "UTF-8"))
                    .append("&Category=").append(URLEncoder.encode(nvl(recordRule.category), "UTF-8"))
                    .append("&StartTime=").append(URLEncoder.encode(sdfUTC.format(recordRule.startTime), "UTF-8"));
            if (recordRule.endTime != null)
                urlBuilder.append("&EndTime=").append(URLEncoder.encode(sdfUTC.format(recordRule.endTime), "UTF-8"));
            urlBuilder.append("&SeriesId=").append(nvl(recordRule.seriesId))
                    .append("&ProgramId=").append(nvl(recordRule.programId))
                    .append("&ChanId=").append(recordRule.chanId)
                    .append("&Station=").append(URLEncoder.encode(nvl(recordRule.station), "UTF-8"))
                    .append("&FindDay=").append(recordRule.findDay)
                    .append("&FindTime=").append(URLEncoder.encode(nvl(recordRule.findTime), "UTF-8"))
                    .append("&ParentId=").append(recordRule.parentId)
                    .append("&Inactive=").append(recordRule.inactive)
                    .append("&Season=").append(recordRule.season)
                    .append("&Episode=").append(recordRule.episode)
                    .append("&Inetref=").append(URLEncoder.encode(nvl(recordRule.inetref), "UTF-8"))
                    .append("&Type=").append(URLEncoder.encode(recordRule.type, "UTF-8"))
                    .append("&SearchType=").append(URLEncoder.encode(recordRule.searchType, "UTF-8"))
                    .append("&RecPriority=").append(recordRule.recPriority)
                    .append("&PreferredInput=").append(recordRule.preferredInput)
                    .append("&StartOffset=").append(recordRule.startOffset)
                    .append("&EndOffset=").append(recordRule.endOffset)
                    .append("&DupMethod=").append(URLEncoder.encode(nvl(recordRule.dupMethod), "UTF-8"))
                    .append("&DupIn=").append(URLEncoder.encode(nvl(recordRule.dupIn), "UTF-8"))
                    .append("&AutoExtend=").append(URLEncoder.encode(nvl(recordRule.autoExtend), "UTF-8"))
                    .append("&NewEpisOnly=").append(recordRule.newEpisOnly)
                    .append("&Filter=").append(recordRule.filter)
                    .append("&RecProfile=").append(URLEncoder.encode(recordRule.recProfile, "UTF-8"))
                    .append("&RecGroup=").append(URLEncoder.encode(recordRule.recGroup, "UTF-8"))
                    .append("&StorageGroup=").append(URLEncoder.encode(recordRule.storageGroup, "UTF-8"))
                    .append("&PlayGroup=").append(URLEncoder.encode(recordRule.playGroup, "UTF-8"))
                    .append("&AutoExpire=").append(recordRule.autoExpire)
                    .append("&MaxEpisodes=").append(recordRule.maxEpisodes)
                    .append("&MaxNewest=").append(recordRule.maxNewest)
                    .append("&AutoCommflag=").append(recordRule.autoCommflag)
                    .append("&AutoTranscode=").append(recordRule.autoTranscode)
                    .append("&AutoMetaLookup=").append(recordRule.autoMetaLookup)
                    .append("&AutoUserJob1=").append(recordRule.autoUserJob1)
                    .append("&AutoUserJob2=").append(recordRule.autoUserJob2)
                    .append("&AutoUserJob3=").append(recordRule.autoUserJob3)
                    .append("&AutoUserJob4=").append(recordRule.autoUserJob4)
                    .append("&Transcoder=").append(recordRule.transcoder);
            if (recordRule.lastRecorded != null)
                urlBuilder.append("&LastRecorded=").append(URLEncoder.encode(sdfUTC.format(recordRule.lastRecorded), "UTF-8"));
        } catch (Exception e) {
            Log.e(TAG, CLASS + " Exception ", e);
            return "";
        }
        return urlBuilder.toString();
    }

}
