package com.gl4a.worker;

import android.app.IntentService;
import android.content.Context;
import android.content.Intent;
import androidx.annotation.Nullable;
import android.util.Log;

import com.gl4a.Gl4Application;


/**
 * Background service for the actions of the app's notifications: dismissing one, marking a
 * to-do done, marking a participating comment read.
 */
public class NotificationHandlingService extends IntentService {
    private static final String EXTRA_NOTIFICATION_ID = "notification_id";

    private static final String ACTION_MARK_TODO_DONE = "com.gl4a.action.MARK_TODO_DONE";
    private static final String EXTRA_ACCOUNT = "account";
    private static final String EXTRA_TODO_ID = "todo_id";
    private static final String ACTION_MARK_PARTICIPATING_READ =
            "com.gl4a.action.MARK_PARTICIPATING_READ";
    private static final String EXTRA_NOTE_ID = "note_id";
    private static final String ACTION_HANDLE_NOTIFICATION_DISMISS =
            "com.gl4a.action.HANDLE_NOTIFICATION_DISMISS";

    public static Intent makeHandleDismissIntent(Context context, int notificationId) {
        return new Intent(context, NotificationHandlingService.class)
                .setAction(ACTION_HANDLE_NOTIFICATION_DISMISS)
                .putExtra(EXTRA_NOTIFICATION_ID, notificationId);
    }

    /** "Mark as done" on one to-do's notification (#178). */
    public static Intent makeMarkTodoDoneIntent(Context context, int notificationId,
            String accountLogin, long todoId) {
        return new Intent(context, NotificationHandlingService.class)
                .setAction(ACTION_MARK_TODO_DONE)
                .setData(android.net.Uri.parse("notification://done/" + notificationId))
                .putExtra(EXTRA_ACCOUNT, accountLogin)
                .putExtra(EXTRA_TODO_ID, todoId);
    }

    /** "Mark as read" on a participating comment's notification (#280). */
    public static Intent makeMarkParticipatingReadIntent(Context context, int notificationId,
            String accountLogin, long noteId) {
        return new Intent(context, NotificationHandlingService.class)
                .setAction(ACTION_MARK_PARTICIPATING_READ)
                .setData(android.net.Uri.parse("notification://read/" + notificationId))
                .putExtra(EXTRA_ACCOUNT, accountLogin)
                .putExtra(EXTRA_NOTE_ID, noteId);
    }

    public NotificationHandlingService() {
        super("NotificationHandlingService");
    }

    @Override
    protected void onHandleIntent(@Nullable Intent intent) {
        if (intent == null) {
            return;
        }

        // Read ID from data URI (set by the make...Intent methods) or fall back to extra.
        int notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1);
        if (intent.getData() != null) {
            try {
                notificationId = Integer.parseInt(intent.getData().getLastPathSegment());
            } catch (NumberFormatException ignored) {}
        }

        switch (intent.getAction()) {
            case ACTION_HANDLE_NOTIFICATION_DISMISS:
                if (notificationId != -1) {
                    NotificationsWorker.handleNotificationDismiss(this, notificationId);
                }
                break;
            case ACTION_MARK_TODO_DONE: {
                String login = intent.getStringExtra(EXTRA_ACCOUNT);
                long todoId = intent.getLongExtra(EXTRA_TODO_ID, -1);
                String token = login != null
                        ? Gl4Application.get().getTokenForLogin(login) : null;
                if (token != null && todoId > 0) {
                    try {
                        // With the to-do's own account, which may not be the active one
                        com.gl4a.ServiceFactory.getForAccount(
                                com.gl4a.gitlab.service.GitLabTodoService.class,
                                NotificationsWorker.apiBaseForLogin(login), login)
                                .markAsDone(todoId)
                                .blockingGet();
                    } catch (RuntimeException e) {
                        Log.d(Gl4Application.LOG_TAG, "Marking to-do " + todoId + " done failed", e);
                    }
                }
                if (notificationId != 0 && notificationId != -1) {
                    NotificationsWorker.handleNotificationDismiss(this, notificationId);
                    androidx.core.app.NotificationManagerCompat.from(this).cancel(notificationId);
                }
                break;
            }
            case ACTION_MARK_PARTICIPATING_READ: {
                String login = intent.getStringExtra(EXTRA_ACCOUNT);
                long noteId = intent.getLongExtra(EXTRA_NOTE_ID, -1);
                if (login != null && noteId > 0) {
                    com.gl4a.utils.ParticipatingInbox.get(this).markRead(login, noteId);
                }
                if (notificationId != 0 && notificationId != -1) {
                    NotificationsWorker.handleNotificationDismiss(this, notificationId);
                    androidx.core.app.NotificationManagerCompat.from(this).cancel(notificationId);
                }
                break;
            }
        }
    }
}
