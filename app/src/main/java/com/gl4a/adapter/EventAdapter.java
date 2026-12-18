/*
 * Copyright 2011 Azwan Adli Abdullah
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.gl4a.adapter;

import android.content.Context;
import android.content.Intent;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.recyclerview.widget.RecyclerView;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.gl4a.R;
import com.gl4a.activities.UserActivity;
import com.gl4a.gitlab.model.GitLabEvent;
import com.gl4a.gitlab.model.GitLabUser;
import com.gl4a.utils.ApiHelpers;
import com.gl4a.utils.AvatarHandler;
import com.gl4a.utils.StringUtils;
import com.gl4a.utils.EventActions;
import com.gl4a.utils.TargetTypes;

public class EventAdapter extends RootAdapter<GitLabEvent, EventAdapter.EventViewHolder> {

    private java.util.Map<Long, String> mProjectPaths = new java.util.HashMap<>();

    public EventAdapter(Context context) {
        super(context);
    }

    public void setProjectPaths(java.util.Map<Long, String> paths) {
        mProjectPaths = paths != null ? paths : new java.util.HashMap<>();
        notifyDataSetChanged();
    }

    @Override
    public EventViewHolder onCreateViewHolder(LayoutInflater inflater, ViewGroup parent,
            int viewType) {
        // THE feed row, as To-dos and Participating use it (#287)
        View v = inflater.inflate(R.layout.row_feed_item, parent, false);
        EventViewHolder holder = new EventViewHolder(v);
        holder.ivGravatar.setOnClickListener(this);
        // Links in the title (#140); the rest of the title still taps through to the item
        holder.tvTitle.setMovementMethod(com.gl4a.widget.RowLinkMovementMethod.getInstance());
        holder.tvTitle.setClickable(false);
        holder.tvTitle.setLongClickable(false);
        holder.tvTitle.setFocusable(false);
        return holder;
    }

    @Override
    public void onBindViewHolder(EventViewHolder holder, GitLabEvent event) {
        GitLabUser actor = event.actor();

        AvatarHandler.assignAvatar(holder.ivGravatar, actor);
        holder.ivGravatar.setTag(actor);

        holder.tvActor.setText(ApiHelpers.getUserNameWithType(mContext, actor));

        SpannableStringBuilder title = StringUtils.applyBoldTags(formatTitle(event));
        // The project, branch or tag and references link as on GitLab web (#140)
        com.gl4a.utils.EventLinks.linkify(title, event, mProjectPaths.get(event.projectId));
        holder.tvTitle.setText(title);

        holder.tvCreatedAt.setText(StringUtils.formatRelativeTime(
                mContext, event.createdAt(), false));

        // What it's about, on the feed's type badge, as on To-dos (#288)
        int iconResId = com.gl4a.utils.FeedTypeIcons.forEvent(event);
        if (iconResId != 0) {
            holder.ivIcon.setImageResource(iconResId);
        }
        holder.ivIcon.setVisibility(iconResId != 0 ? View.VISIBLE : View.GONE);

        CharSequence content = formatDescription(event);
        // Not the title again under it, e.g. a milestone's or an issue's title already in the
        // line above (#370)
        if (content != null && event.note == null && event.pushData == null
                && title.toString().contains(content)) {
            content = null;
        }
        holder.tvDesc.setText(content);
        holder.tvDesc.setVisibility(content != null ? View.VISIBLE : View.GONE);
        holder.tvTitle.setVisibility(title.length() > 0 ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onClick(View v) {
        if (v.getId() == R.id.iv_gravatar) {
            GitLabUser actor = (GitLabUser) v.getTag();
            Intent intent = UserActivity.makeIntent(mContext, actor);
            if (intent != null) {
                mContext.startActivity(intent);
            }
        } else {
            super.onClick(v);
        }
    }

    /** Rows on the timeline line (#287), not cards with dividers. */
    @Override
    public boolean isCardStyle() {
        return false;
    }

    @Override
    public boolean hasDividers() {
        return false;
    }

    /**
     * Returns a human-readable title for the event, matching GitLab web's activity feed format.
     * GitLab events carry action_name + target_type; push events carry a push_data sub-object.
     * Actions and types are read through EventActions and TargetTypes, which know GitLab's full
     * lists; anything else still reads as words (#377).
     */
    private String formatTitle(GitLabEvent event) {
        String action = event.actionName != null ? event.actionName : "";
        String targetType = event.targetType;
        // For push events target_title is the project name; for others it is the noteable title.
        String projectOrTitle = !TextUtils.isEmpty(event.targetTitle) ? event.targetTitle : "";
        // Resolved project path (e.g. "testg/octolab"), may be null if not yet loaded.
        String projectPath = mProjectPaths.get(event.projectId);

        if (event.pushData != null) {
            GitLabEvent.PushData pd = event.pushData;
            String ref = pd.ref != null ? pd.ref : "";
            // For push events targetTitle IS the project name — use path if available, else title.
            String proj = projectPath != null ? projectPath : projectOrTitle;
            // GitLab's push_data.action is "removed" for a deleted branch or tag (#377)
            if ("tag".equalsIgnoreCase(pd.refType)) {
                return EventActions.isRefRemoved(pd.action)
                        ? mContext.getString(R.string.event_delete_tag_title, ref, proj)
                        : mContext.getString(R.string.event_create_tag_title, ref, proj);
            }
            if (EventActions.isRefRemoved(pd.action)) {
                return mContext.getString(R.string.event_delete_branch_title, ref, proj);
            }
            if (EventActions.isRefCreated(pd.action)) {
                return mContext.getString(R.string.event_create_branch_title, ref, proj);
            }
            return mContext.getString(R.string.event_push_title, ref, proj);
        }

        EventActions.Kind kind = EventActions.kind(action);

        // A project's own event: "Project" on newer GitLab, none on older (#377)
        if (TargetTypes.isProject(targetType)
                || targetType == null && isProjectAction(kind)) {
            String title = formatProjectTitle(kind, action, event, projectPath);
            if (title != null) return title;
        }

        if (targetType == null) {
            return EventActions.sentence(action);
        }

        int iid = event.targetIid != null ? event.targetIid.intValue() : 0;

        if (TargetTypes.isNote(targetType)) {
            // Any kind of comment, a line of a diff's too (DiffNote) (#377)
            return formatNoteTitle(action, event, projectPath);
        }
        if (TargetTypes.isWorkItem(targetType)) {
            // An issue as newer GitLab sends it, without saying which type: with its
            // number and title as an issue's, named "work item" as GitLab does (#376)
            switch (kind) {
                case CLOSED:   return mContext.getString(R.string.event_work_item_close_title,  iid, projectOrTitle);
                case REOPENED: return mContext.getString(R.string.event_work_item_reopen_title, iid, projectOrTitle);
                default:       return mContext.getString(R.string.event_work_item_open_title,   iid, projectOrTitle);
            }
        }
        if (TargetTypes.isIssue(targetType)) {
            switch (kind) {
                case CLOSED:   return mContext.getString(R.string.event_issues_close_title, iid, projectOrTitle);
                case REOPENED: return mContext.getString(R.string.event_issues_reopen_title, iid, projectOrTitle);
                default:       return mContext.getString(R.string.event_issues_open_title,  iid, projectOrTitle);
            }
        }
        if (TargetTypes.isMergeRequest(targetType)) {
            // GitLab names a merge "accepted" (#377)
            switch (kind) {
                case CLOSED:   return mContext.getString(R.string.event_pr_close_title,  iid, projectOrTitle);
                case MERGED:   return mContext.getString(R.string.event_pr_merge_title,  iid, projectOrTitle);
                case REOPENED: return mContext.getString(R.string.event_pr_reopen_title, iid, projectOrTitle);
                case APPROVED: return mContext.getString(R.string.event_pr_approve_title, iid, projectOrTitle);
                default:       return mContext.getString(R.string.event_pr_open_title,   iid, projectOrTitle);
            }
        }
        if (TargetTypes.isMilestone(targetType) && !TextUtils.isEmpty(event.targetTitle)) {
            // With its title, when GitLab gives it (#370)
            switch (kind) {
                case OPENED:    return mContext.getString(R.string.event_milestone_open_title, event.targetTitle);
                case CLOSED:    return mContext.getString(R.string.event_milestone_close_title, event.targetTitle);
                case REOPENED:  return mContext.getString(R.string.event_milestone_reopen_title, event.targetTitle);
                case DESTROYED: return mContext.getString(R.string.event_milestone_delete_title, event.targetTitle);
                default: break;
            }
        }
        if (TargetTypes.isDesign(targetType) && !TextUtils.isEmpty(event.targetTitle)) {
            // GitLab's words for designs: added, updated, removed (#377)
            switch (kind) {
                case CREATED:   return mContext.getString(R.string.event_design_add_title, event.targetTitle);
                case UPDATED:   return mContext.getString(R.string.event_design_update_title, event.targetTitle);
                case DESTROYED: return mContext.getString(R.string.event_design_remove_title, event.targetTitle);
                default: break;
            }
        }
        if (TargetTypes.isWikiPage(targetType)) {
            String page = wikiTitleOf(event);
            if (page != null) {
                switch (kind) {
                    case CREATED:   return mContext.getString(R.string.event_wiki_create_title, page);
                    case UPDATED:   return mContext.getString(R.string.event_wiki_update_title, page);
                    case DESTROYED: return mContext.getString(R.string.event_wiki_delete_title, page);
                    default: break;
                }
            }
        }
        // Any other (a snippet, a user, a milestone without its title, a type GitLab adds
        // later): GitLab's action and type as 1.6.6 showed them, the title on the line below
        return EventActions.sentence(action) + " " + targetType;
    }

    /** Actions GitLab gives a project itself, without a target type on older GitLab (#377). */
    private static boolean isProjectAction(EventActions.Kind kind) {
        switch (kind) {
            case CREATED:
            case IMPORTED:
            case JOINED:
            case LEFT:
            case EXPIRED:
            case TRANSFERRED:
                return true;
            default:
                return false;
        }
    }

    /**
     * A project's own event, naming the project as GitLab web does ("Joined project X"): by its
     * path once known (it then links), else the name GitLab gave (#377). Null for an action
     * without its own wording.
     */
    @Nullable
    private String formatProjectTitle(EventActions.Kind kind, String action, GitLabEvent event,
            @Nullable String projectPath) {
        String name = projectPath != null ? projectPath
                : TargetTypes.isProject(event.targetType) && !TextUtils.isEmpty(event.targetTitle)
                ? event.targetTitle : null;
        int res;
        switch (kind) {
            case CREATED:     res = R.string.event_project_create_title; break;
            case IMPORTED:    res = R.string.event_project_import_title; break;
            case JOINED:      res = R.string.event_project_join_title; break;
            case LEFT:        res = R.string.event_project_leave_title; break;
            case EXPIRED:     res = R.string.event_project_expire_title; break;
            case TRANSFERRED: res = R.string.event_project_transfer_title; break;
            default:
                // Anything else about a project: GitLab's action and "project"
                return EventActions.sentence(action) + " project"
                        + (name != null ? " [b]" + name + "[/b]" : "");
        }
        // Without a name yet (older GitLab sends none): "Joined project"
        return name != null ? mContext.getString(res, name)
                : mContext.getString(res, "").replace(" [b][/b]", "");
    }

    /** A wiki page's title, as GitLab gives it with the event. */
    @Nullable
    private static String wikiTitleOf(GitLabEvent event) {
        if (!TextUtils.isEmpty(event.targetTitle)) return event.targetTitle;
        if (event.wikiPage != null && !TextUtils.isEmpty(event.wikiPage.title)) {
            return event.wikiPage.title;
        }
        return null;
    }

    private String formatNoteTitle(String action, GitLabEvent event, String projectPath) {
        com.gl4a.gitlab.model.GitLabComment note = event.note;
        if (note != null && note.noteableType != null && note.noteableIid > 0) {
            // What it's on, as GitLab web names it: "issue" (also when sent as a work item, as
            // GitLab web and To-dos (#376)), "merge request", "snippet", "design"...
            String type = TargetTypes.noun(note.noteableType);
            // Its number as GitLab writes it: "!39" for a merge request, an epic's "&5"; none
            // for a design or wiki page, whose iid isn't what GitLab web shows (#377)
            String prefix = TargetTypes.referencePrefix(note.noteableType);
            String reference = prefix != null ? prefix + note.noteableIid : null;
            // Build: "Commented on issue #33 – Issue title at testg/octolab"
            StringBuilder sb = new StringBuilder(EventActions.sentence(action));
            if (reference != null) {
                sb.append(" [b]").append(type).append(" ").append(reference).append("[/b]");
            } else {
                sb.append(" ").append(type);
            }
            if (!TextUtils.isEmpty(event.targetTitle)) {
                sb.append(" – ").append(event.targetTitle);
            }
            if (projectPath != null) {
                sb.append(" at [b]").append(projectPath).append("[/b]");
            }
            return sb.toString();
        }
        // Fallback: no note detail available
        return TextUtils.isEmpty(event.targetTitle)
                ? EventActions.sentence(action) + " a comment"
                : EventActions.sentence(action) + ": " + event.targetTitle;
    }

    /**
     * Returns optional descriptive text shown below the title.
     */
    private CharSequence formatDescription(GitLabEvent event) {
        if (event.pushData != null) {
            GitLabEvent.PushData pd = event.pushData;
            if (pd.commitTitle != null) {
                return pd.commitTitle;
            }
            return null;
        }

        if (event.note != null && !TextUtils.isEmpty(event.note.body)) {
            return event.note.body;
        }

        // A project's event names it in the title already (#377)
        if (TargetTypes.isProject(event.targetType)) {
            return null;
        }

        if (!TextUtils.isEmpty(event.targetTitle)) {
            return event.targetTitle;
        }

        return null;
    }

    /**
     * The Class EventViewHolder.
     */
    public static class EventViewHolder extends RecyclerView.ViewHolder {
        private EventViewHolder(View view) {
            super(view);
            ivGravatar = view.findViewById(R.id.iv_gravatar);
            tvActor = view.findViewById(R.id.tv_actor);
            tvTitle = view.findViewById(R.id.tv_title);
            tvDesc = view.findViewById(R.id.tv_desc);
            tvCreatedAt = view.findViewById(R.id.tv_created_at);
            ivIcon = view.findViewById(R.id.iv_type_icon);
        }

        private final ImageView ivGravatar;
        private final TextView tvActor;
        private final TextView tvTitle;
        private final TextView tvDesc;
        private final TextView tvCreatedAt;
        private final ImageView ivIcon;
    }
}
