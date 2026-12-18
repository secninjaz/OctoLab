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
import com.gl4a.gitlab.model.GitLabIssue;

import android.content.Context;


public class RepositoryIssueAdapter extends IssueAdapter {
    // Rows from here don't say where they're from (a group's own epics, #312)
    private String mHomePath;

    public RepositoryIssueAdapter(Context context) {
        super(context);
    }

    public void setHomePath(String path) {
        mHomePath = path;
    }

    /** Where the item is from, unless it's this list's own group or project (#312, #382). */
    @Override
    protected String fromOf(GitLabIssue issue) {
        // GitLab webUrl: https://host/namespace/project/-/issues/{iid}
        //                https://host/namespace/project/-/merge_requests/{iid}
        //                https://host/groups/group/subgroup/-/epics/{iid}
        String repoDisplay = "";
        if (issue.isEpic()) {
            String group = issue.groupPath();
            if (group != null) repoDisplay = group;
        } else if (issue.webUrl != null) {
            try {
                // The project's whole path, a nested one's too (#378)
                String[] project = com.gl4a.utils.ApiHelpers.projectFromWebUrl(issue.webUrl);
                if (project != null) {
                    repoDisplay = project[0] + "/" + project[1];
                } else {
                    java.util.List<String> segs =
                            android.net.Uri.parse(issue.webUrl).getPathSegments();
                    // segs: [namespace, project, -, issues/merge_requests, iid]
                    if (segs.size() >= 2) repoDisplay = segs.get(0) + "/" + segs.get(1);
                }
            } catch (Exception ignored) {}
        }
        return repoDisplay.equals(mHomePath) ? null : repoDisplay;
    }
}
