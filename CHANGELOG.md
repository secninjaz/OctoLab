# Changelog

All notable changes to OctoLab are documented here.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased]

## [1.6.8.1] - 2026-12-29

### Fixed
- The login form showed “Authenticating…” behind it and an empty-field error on the token field as soon as it opened; both now appear only while a sign-in is being checked, or the field was edited (#438, [GitHub #11](https://github.com/secninjaz/OctoLab/issues/11))
- Coming back from the browser without finishing the gitlab.com sign-in left the welcome screen on “Authenticating…” until Back was pressed; it is idle again, and a later answer still signs in (#438, [GitHub #11](https://github.com/secninjaz/OctoLab/issues/11))

## [1.6.8] - 2026-12-22

### Added
- Custom headers for a self-hosted GitLab behind a proxy that needs its own, such as Cloudflare Access: set them when signing in, under the server address, or later from the account menu, one "Name: value" per line as in glab. They are kept encrypted like the token and sent with every request to that account's server, signing in (token or OAuth) and background notification checks included, and never to another server; a sign-in a proxy refuses says so (#381, [GitHub #8](https://github.com/secninjaz/OctoLab/issues/8))
- A project's pipelines list, as on GitLab, from a Pipelines row on the About tab and from links to it (with the link's tab and filters): All, Finished, Branches and Tags tabs, newest first, 20 at a time as you scroll, each row with its status, the commit's title, "#12 · branch · short commit ID", who started it and when, its stages' statuses and its duration, opening the pipeline. GitLab's filters (trigger author, branch, tag, status, source) are in the ⋯ panel. A long branch name shows in full, the row a line or two taller. Shown only where CI/CD is on and your role may see pipelines (#372)
- A Pipelines tab on a merge request, after Commits and Changes, listing its pipelines newest first in the same rows as a project's list, 20 at a time as you scroll, each opening its pipeline's page (a fork's in the fork). It loads when first shown and shares what it loads with the Commits tab, so whichever you open second shows at once and asks GitLab only for what's missing; pull to refresh asks for both again (#390, [GitHub #1](https://github.com/secninjaz/OctoLab/issues/1))
- Pipeline status on commits and merge requests, as on GitLab: commit rows in a project's Commits list, a file's history, a comparison and a merge request's Commits tab, and the About tab's last commit, show their latest pipeline's status icon on the right, which opens the pipeline; a commit's page shows its latest pipeline with its status, number and branch. Merge request rows in Home's tabs (Assigned, Created, Reviews, Mentioned, Participating) and in Search show their head pipeline's status icon too, as a project's list does, filled in just after the rows show. Shown only where CI/CD is on and your role may see pipelines; one request per page of commits or merge requests (a few for a Search page across many projects), none for the commit page (#372, #390, #398)
- Commit signatures, as on GitLab: a commit's page, and a release's page for its commit and its tag, show GitLab's Verified or Unverified badge, and tapping it shows GitLab's details. In commit rows a Verified commit's short ID is drawn as GitLab's green Verified badge, and any other signature keeps its badge after the ID. Verified needs the committer's email verified too, as on GitLab; otherwise the badge reads Unverified and its details say why. Lists need no extra request; a release's page makes one small request each, the tag's where GitLab reports a tag's signature (today X.509 only) (#398)
- Commit rows show the commit's short ID after GitLab's commit icon and read "<author> authored 2 hours ago"; in a project's Commits list and a file's history the commit's tag follows, with GitLab's tag icon ("9e245abc · v1.6.7"), or "2 tags" when it has more, and a single tag opens the repository at it. A long press on a row offers Copy commit SHA and Browse files at this commit (#398)
- A long press on any tappable commit ID offers Copy short ID and Copy full ID: a commit page's title, a release's commit, and commit links in text such as "added 2 commits", "mentioned in commit" or a comment (a tap still opens the commit). A commit's page also has GitLab's "Copy commit SHA" in its ⋮ menu (#398)
- Richer rows in a project's Releases list, as on GitLab: the author's picture and name, the commit's short ID, the tag, its milestones and its number of assets, besides the name, date and Upcoming or Historical label, all at no extra request; the picture opens the author's profile (#393)
- A commented line in a file's changes shows its first commenter's picture at its start, as on GitLab; tapping it opens the line's threads and scrolls to them (#392)
- Bookmarked issues, merge requests, epics and commits show their author's picture with the item's type icon in its corner, as Activity's rows do; a commit's author without a GitLab account shows by their Gravatar or initials, as in commit lists. A new bookmark keeps its author from the page at no extra request; older bookmarks get theirs once, many in one request, when the Bookmarks tab is shown. A milestone, which has no author on GitLab, keeps its type icon (#379)

### Changed
- All the text in list rows is now as narrow as their titles: author and date lines, "#12 opened … by …", numbers, statuses, counts and descriptions, in every list. Fixed-width text such as commit IDs and usernames, and label pills, keep their full width; comments, descriptions and other page text are unchanged (#379)
- Rows the same size as the others: bookmark pictures, logos and type icons are as large as the pictures in work item and merge request rows, with the corner icon in proportion, and a bookmark's second line ("fdroid/fdroiddata!47014"), a milestone row's group or project line, and a pipeline's job, parallel-job and linked-pipeline rows' names and "#id · stage" lines are the size of those rows' lines (#379)
- A release's assets look like its evidence rows: each name a link in the same blue, in larger text, GitLab's icon for its kind on the left, a source code download's mark right after the name and a link's external mark at the row's right. Tapping an asset downloads it in the app as before (#393, #379)
- On Android 13 and later, copying a commit ID or an evidence SHA no longer shows the app's own "copied" message, as Android already confirms every copy; on Android 12 and older it shows as before (#398)

### Fixed
- Comments in a file's changes (from a merge request's Changes tab or a commit's page) were shown in the diff's fixed-width font with markup as text, in a plain box headed "Name added a note on date"; comments past the first 100 notes, and a commit's comments on lines, didn't show at all. They're now shown as on the Discussion tab: GitLab's formatting, the author's picture, name and time, a thread's replies together in one card under the line they were made on, thread by thread, with reactions, collapsed resolved threads and the Discussion tab's ⋯ menu for your role (Share, Add reaction, Resolve or Unresolve thread, Delete; Reply and Edit come later). Comments on an older version of the changes are left out, as on GitLab's Changes tab. Nothing more is asked of GitLab when the file opens. A commit's file offers Share and reactions only, and its lines no longer offer Add comment, which always failed (#392)
- Deleting a comment in a merge request's file opened from the merge request failed; it now works and keeps the page where it was (#392)
- A project with the same path on two of your accounts or servers could be taken for the other one's (#392)
- The comment count on each file in a merge request's Changes tab counted system notes, comments on an older version of the changes and comments on no line; it now counts exactly what the file shows (#392)
- Commit IDs were shown at 7, 8 or 10 characters depending on the screen; every one is now GitLab's 8-character short ID, and a release's page shows its commit also when GitLab sends only the full SHA (#398)
- The commit links in a merge request's "added 2 commits" opened the merge request's Files tab; they now open that commit's page, as "mentioned in commit" links do. Links to a merge request's changes without a commit still open its Files tab (#398)
- Resolve thread and Unresolve thread were offered on every resolvable thread, also where you may not resolve it, such as a project you aren't a member of, and failed with "403 Forbidden"; they're now offered only where GitLab says you may, as on GitLab, in merge requests, issues, epics and a merge request's file opened after its comments have loaded. GitLab's answer comes with the comments, at no extra request; where it doesn't say, or a server refuses the question, they're offered as before (#386)
- Resolving a thread or deleting a comment whose answer came after its page was left could crash the app (#389)
- In work item and merge request rows, the milestone or due date icon was missing when the line wrapped before it; the icon now starts the line with it, and rows that fit on one line look exactly as before (#379)
- In the video player, moving the seek bar in some videos, such as screen recordings, jumped back by many seconds or to the start; it now goes to the point chosen, also when a video is opened again where it was left (Android 8 or later). Back while the playback controls were shown only hid them, or did nothing; it now leaves the player, or full screen, in one press, and the controls stay shown their full time. Only a tap shows or hides the controls, no longer a swipe, drag or long press (#395)
- A video linked in an item both by its project's path and by its project's number had its first frame read twice; it's now read once (#395)

## [1.6.7] - 2026-12-18

### Fixed
- On a commit's page, tapping a merge request or the parent commit flashed a yellow highlight; each such row, and the branches and tags rows, is now tapped as a whole, with the same ripple as the changed files, and opens what it did before. A merge commit lists each parent on its own row. The branches and tags rows show GitLab's branch and tag icons and an arrow that points down while their list is open, and each branch or tag in it, or a commit's only one, opens the repository at it (#384, #386)
- Opening a merge request, an issue or an epic asked GitLab for its reactions twice, once for the reactions under the description and once for the React menu; they're now asked once and shared (#378)
- A release's notes are shown in GitLab's own formatting, sent with the release, instead of being sent back to GitLab to format, which took two more requests, the first of them refused on gitlab.com (#386)
- Tapping an Activity or To-dos row opened nothing when the tap landed on its text; only links like #96 worked. Tapping anywhere on the row now opens its item, and links in the text still open their own page (#376)
- Activity showed issues that newer GitLab sends as work items as "Opened WorkItem" or "Closed WorkItem", without their number or title, and tapping one opened the project; they now read "Opened issue #96 – title", as on GitLab and in To-dos, with the issue icon, and open the item. Such to-dos can also be unsubscribed from and bookmarked as issues (#376)
- Tapping a to-do about something other than an issue or merge request, such as an alert, a design, a vulnerability, a wiki page, an access request or an SSH key, opened the issue screen, with the wrong item or none; it now opens that item's page, in the app where it has one, else in the browser, as tapping a to-do's notification does; an epic's to-do opens the epic (#377)
- A comment on a merge request read "Commented on merge request #39" in Activity; it now reads "!39", as GitLab writes it. The messages after unsubscribing from a merge request also read "MR !39" (#376)
- The Work items screen's Mentioned tab left out issues whose to-dos newer GitLab sends as work items; they are now listed (#377)
- Activity's Issues filter left out issues that newer GitLab sends as work items, as GitLab can't be asked for those alone; it now asks for all activity, as many items a page as before, and shows the issues among them. While the end of the list is in view it loads at most three pages by itself since you last scrolled, however few issues they show, then says "Scroll for more" until you scroll. Starred shows the issues among each starred project's 10 latest events (#377)
- Links to an incident (/-/issues/incident/7, also its Timeline, Metrics and Alerts tabs) open it in the app, as the issue it is, and a project's incidents list opens its work items; they opened in the browser (#377)
- A group's work item link (/groups/…/-/work_items/7) to something that isn't an epic, such as a group's own issue, opens it in the app instead of showing the epic as not found: on the epic's page, titled with its own type and reference ("Issue #7"), with its description, labels, assignees and dates, its status, parent and health where GitLab has them, and its comments, with a comment box where GitLab allows commenting, replies in a thread, Edit and Delete on the comments GitLab lets you change, as on an issue, and reactions on it and its comments that can be added and removed (#377)
- After editing, closing or reopening an issue opened from the Work items screen's Mentioned tab, the tab reloaded without the issues it had shown before; it now lists them all again (#377)
- In Activity, merged merge requests read "Opened merge request", and approvals were missing their wording; they now read "Merged merge request" and "Approved merge request", as on GitLab (#377)
- Comments on a line of a merge request's changes read "Commented on DiffNote"; they now read like other comments, with the comment icon (#377)
- Activity showed project, design and wiki page events by GitLab's internal type names; they now read "Created project", "Joined project", "Left project", "Added design" or "Updated wiki page" with the project, design or page, and a wiki page event opens the page (#377)
- A deleted branch or tag in Activity read "Pushed to" or "Created tag" and opened the deleted branch; it now reads "Deleted branch" or "Deleted tag" and opens the project (#377)
- A job's source showed newer values as GitLab's internal names, e.g. "duo_workflow"; they now read as on GitLab, e.g. "Agent Session", or in plain words (#377)
- On servers that rename their work item types, an epic's child counts left out renamed epics and issues, and the issue edit screen's Parent list could stay empty; types are now told apart by what they are, not by their name (#377)
- Project and group logos, attachments and images from a project's files in a private project or group could show the letter tile or fail to load, as GitLab doesn't accept the app's sign-in on their web addresses; they are now asked for at GitLab's API addresses, which do. Images from files in projects in subgroups, and images in comments shown as web pages, load too (#378)
- Sign-in details are only sent to your GitLab server: a picture, video thumbnail, file, download or video you play that GitLab sends on to another address, or a release download link to another site, no longer takes them along (#378)
- While GitLab asks the app to wait before loading more pictures, profile pictures and project logos no longer try other ways meanwhile, and load again once the wait is over (#378)
- Pictures and video thumbnails in descriptions and comments stayed on the error picture after GitLab asked the app to wait before loading more; they now load again by themselves once the wait is over (#378)
- A picture, video thumbnail or file in an item, kept on the server of another of your accounts, was loaded with that other account's sign-in; what a screen shows is now only signed in on the server of the account whose data it shows, and loads without sign-in from anywhere else. The side menu's and account lists' pictures and notifications still use each account's own (#378)
- After switching accounts, profile pictures, logos, pictures in notes, files and videos that a screen had started loading could load as the account switched to, from its server, and logos were kept for the wrong account; each now loads as the account of the screen showing it, and a closed screen's pictures are no longer asked for (#378)
- Profile pictures and project and group logos were downloaded again after each start of the app, and in long lists such as a milestone's Participants GitLab could refuse more pictures for a while (too many requests). They are now kept on the phone in a store of their own, of up to 50 MB, at the size they're shown, and used without asking GitLab while the version GitLab gives for it stays the same, or for a week for a picture without a version, such as Gravatar's; after that, or when GitLab gives a new version, GitLab is only asked whether the picture changed, and it's downloaded again only if it did. It's downloaded in full when no ETag or Last-Modified is stored for it, as for pictures saved by earlier versions of the app, which are kept and used for a week, so updating doesn't download them all again, and downloaded in full after their week. Pictures in items keep their own store. Logos are kept per account, and removed with the account (#378)
- In lists, scrolling past project logos could leave other rows' pictures on their initials; pictures are now only loaded for rows on screen, and not for rows already showing someone else (#378)
- The first long press to select text, or the first tap, in a description, comment, commit message or release notes longer than the screen scrolled the page up to the start of that text, so an image opened only after the jump and a selection stretched across much of the text; the page now stays where it is (#378)
- In descriptions and comments with a table, a code block or a collapsible section, pictures were shown larger than in other comments, as much as the screen's pixel density, so they looked blurry and a small one could fill the width; they now show at the same size as in other comments, only made smaller to fit (#378)
- Pictures in the comment editor's Preview tab and on wiki pages didn't show (on wiki pages as broken pictures, though tapping one opened it), as GitLab sends them for its own web page to fill in; they now show as in a posted comment, those on your GitLab server signed in and those from other sites without sign-in, and links and pictures written relative to the page lead where they do on GitLab (#378)
- Groups sorted by latest activity, in a list of more than 16 groups (13 signed out), were asked for their activity in a request GitLab refused as too large, and then one request each; they are now asked in requests of a size GitLab takes, 16 groups each (13 signed out) (#378)
- In a comparison of more than 30 commits, or a page of commits signed out, GitLab refused the app's request for the GitLab accounts of the commits' authors as too large, so they showed their Gravatar or initials instead of their GitLab profile picture; they are now asked in requests of a size GitLab takes (#378)
- Signed out, in lists of 19 or more issues or merge requests, GitLab refused the app's request for their labels' colours as too large, so the labels showed without colours; they are now asked in requests of a size GitLab takes (#378)
- On a commit with 20 or more comments (16 or more signed out), GitLab refused the app's request for its comments' reactions, formatting and editors, so "Edited by" didn't show, and each comment's formatting and reactions were asked for with requests of their own; a commit's comments now come with them in one request for up to 100 (#378)
- Comments on a commit and the comment editor's preview were formatted against the project last opened in another screen, possibly on another server, rather than their own, so references such as #12 could link to the wrong project or to none; where that project didn't exist on the server, GitLab refused each one and the app asked again without a project, two requests each. They are now formatted against their own project, one request each (#378)
- Animated GIFs, and pictures wider than the comment though narrower than the screen, in descriptions and comments could run past the comment and lose their right side; they are now fitted to its width, as video thumbnails are, also in comments formatted ahead of scrolling and after the phone turns (#378)
- At larger font sizes and in landscape, the toolbar's second line (such as the project under a screen's title) was cut at the bottom; the toolbar now grows to fit both lines when they need more room, and keeps its usual height otherwise (#379)
- A long project name in a To-dos or Participating group header pushed the mark-read and expand buttons off the screen; the name now ends in "…" and the buttons keep their place at the right (#385)
- Internal snippets read "Private" with a lock; they now read "Internal" with GitLab's shield, as on GitLab (#383)
- After a link was opened with an account on another server, chosen in "Choose an account", going back to the earlier screens loaded them as that account, from its server, and they failed to load. Each screen now keeps the account it was opened with, also when Android re-creates it, and a link tapped in the app that switches to another account opens in a task of its own, a separate entry in recent apps, with its Up arrow and Detach as before, so the earlier screens stay as they were. A screen whose account was signed out meanwhile closes (#378)
- While a server was typed on the sign-in screen to add an account, the signed-in account's requests, pictures and logo lookups could go to that server with its sign-in; they now always go to the account's own server (#378)
- A sideways swipe on the code above a comment on a merge request's changes, or on a "Suggested change", switched tabs unless it landed exactly on the code's lines, a small target for one or two lines; a sideways swipe anywhere on the comment's card or the suggestion's box (its file name, header and edges) now scrolls the code, and only swipes outside it switch tabs. Scrolling the list up and down, taps and links work as before (#384)
- Opening someone's profile asked GitLab for their groups, which GitLab has no API for, and for their memberships, which GitLab answers only for admins, and was refused both times, on every profile. Their groups are no longer asked; their memberships ("Member of") are asked only by an account GitLab says is an admin, and when GitLab refuses even then (as with Admin Mode, which the app's sign-in doesn't ask for), not again until that account signs in again; the section is left out without an error (#378)
- What GitLab refuses for an account's access or a server's tier is no longer asked again each time: a group page asked for its epics on every open where the group's tier has none, an issue's page asked twice for its status, weight, iteration and health on servers that don't have them, and a milestone's page asked twice for its burnup chart on servers without it. Each is now asked once and left out from then on: the epics for that account until it signs in again, the others for that server (#378)
- A video on a wiki page, in a description or comment shown as a web page, or in the comment preview was downloaded whole each time the page opened, even without playing it; it now shows as in a comment, its first frame with a play button, read with only the part of the file the frame needs and kept while the app runs, and opens in the app's player when tapped (#378)
- A file opened in the app, such as a text or JSON file, kept "Downloading …" under its name after it was shown; it now shows the file's size once it's loaded (#378)
- The comment editor's Preview tab couldn't be scrolled when the preview was longer than its space, though it showed a scroll bar; it now scrolls up and down, and wide code blocks and tables still scroll sideways (#378)
- Links to a section of the same page (such as a wiki page's table of contents) on a wiki page, a project's README, a description or comment shown as a web page, or the comment preview went nowhere; they now go to that section, and links to other wiki pages still open them in the app (#378)
- A picture opened in the app while GitLab asked the app to wait showed as broken; it now shows the loading state with GitLab's wait under its name, and loads by itself once the wait is over (#378)
- Adding or removing a reaction on an epic or one of its comments failed without a word: GitLab answered "not found" to them on its older epics API, which it has deprecated. They're now added and removed through its work items API, as GitLab recommends, and a reaction GitLab doesn't take anywhere in the app now says so, with GitLab's reason (#378)
- "Resolve thread" on an epic's thread did nothing; it now resolves and reopens the thread as on an issue (#378)
- While GitLab asked the app to wait before loading more pictures, pictures shown more than a minute before (in a wiki page, a comment or the picture viewer) didn't show when opened again during the wait; they now show from the phone, to the account that loaded them (#378)

### Changed
- A release's page shows what GitLab web's does: its commit and its tag, shown as GitLab's tag icon and the tag's name without "On tag" (both open in the app, in the blue of the app's other links instead of orange), its milestones with their issue progress, its assets, in rows as compact as the app's other lists, with GitLab's icon for each kind of link (packages, images, runbooks, other) and GitLab's marks (external content on links, download on source code), its source code downloads always (they were left out when a release had other links), and its evidence collection, where only the file's name is a link, in the same blue, opening the evidence's JSON in the app (a link to it elsewhere opens it the same way, not the release's page). An upcoming release reads "Upcoming Release" instead of "Pre-release", and "Will be released" by whom and when, one released before it was created "Historical release", and any other release shows no label, as on GitLab, instead of "Final release", in the release list too. No more requests than before (#386)
- An issue's status, parent, weight, iteration, dates and health, who last edited a description, an epic's labels, assignees, parent and child items, and a milestone's work items are asked for in the way newer GitLab expects, so they keep showing on GitLab 20.0, which drops the older way; older servers are still asked the older way (#377)
- An epic's formatted description, the issue edit screen's fields and statuses, and the status of pipelines and jobs are asked for in the way GitLab now recommends, with the older way kept for older servers (#377)
- To-dos and their notifications describe the kinds of to-do that only showed the action's name in GitLab's words, such as "approved your merge request !3", "reviewed your merge request !3", "has requested access to project …" and "Your SSH key is expiring soon"; the others read as before. The To-dos list names a task or an incident by its type ("Task #7", "Incident #5") where it said "Issue", and names alerts, designs and other items it named nothing for (#377)
- Activity shows GitLab's icons for designs, alerts, projects, wiki pages and vulnerabilities, in To-dos too (#377)
- The Work items screen's Mentioned tab loads each page of 50 to-dos with one request, its labels' colours included, instead of four and one more for each project; a page with nothing in the chosen state goes on to the next by itself, four requests at most. Servers that can't answer it that way are asked as before, and so is a page whose request fails for another reason (#377)
- On older servers, what the app learns a server can't answer (GitLab's newer work item fields, CI status names, an epic's newer description query, the Mentioned tab's query) is remembered for that server, so it's asked again the older way at most once, not on every screen and every app start (#377)
- A milestone's page shows the first 12 items of each work item and merge request section, then 20 more with each Show more, and its Participants and Labels tabs start from its first 20 work items and read 100 more each time the end of the list comes into view, as the app's other lists do (also when the list doesn't fill the screen), saying "From the first 20 of 57 work items" while there are more, so its requests stay well within GitLab's limits; what they have read is kept when the phone turns (#377)
- Work item and merge request rows show the milestone and a work item's due date after the number, with their icons ("#379 · ◇ 1.6.7 · 20 Dec"), as GitLab web's lists do and as epics show their dates; the right-hand column keeps the comment count and, on merge request rows, the pipeline status. A long line ends in "…", never cutting the number. In every list with these rows: a project's work items and merge requests, the Work items and Merge requests screens' tabs, an epic's child items, search, and a milestone's page, where only the due date is shown, as the milestone is the page's own (#382)
- A milestone's Merge requests section rows show each merge request's pipeline status icon in the right-hand column, as the app's merge request lists do, passed with warnings included; it comes with the rows, no more requests than before (#382)
- The app's text is in GitLab's text font, GitLab Sans, as on GitLab web: lists, screens, buttons, tabs, menus, dialogs, and comments, descriptions, Markdown files, READMEs, wikis and job pages, with its own bold and italic; list titles, page titles and section headings are a little narrower than other text, as they were before; code stays in GitLab Mono, a commit's message and SHAs stay fixed-width, and text sizes still follow Android's font size (#379)
- A project's visibility is GitLab's icon right after its name on the About card, as on GitLab web, in place of the separate Public, Internal or Private row (#383)
- Project lists, group rows and snippets show GitLab's own icons for visibility: the globe for public, the shield for internal and the lock for private (#383)

## [1.6.6] - 2026-12-11

### Added
- Pipelines open in the app, as on GitLab: "Pipeline #id" with its status and commit title; who started it and when it finished, its commit, branch or tag, merge request, GitLab's badges (latest, branch, merge request…), job count and duration; tabs for the pipeline (its stages with their jobs, parallel jobs together, and its upstream and downstream pipelines), all jobs (failed ones first), failed jobs and test counts; Share, Open in browser, Bookmark (listed in Bookmarks) and Copy commit SHA. Shown to the roles GitLab shows pipelines to; nothing is run, retried or cancelled from the app (#171)
- Jobs open in the app: their status, stage, durations, runner, tags, pipeline and commit, and their log as on GitLab, in its dark terminal box, the same in both themes, in GitLab's colours, with its collapsible sections and their durations, numbered as on GitLab; a long log shows its end ("Showing last 500 KiB of log.") with Show complete raw for the rest; the runner's timestamps are read as GitLab reads them, and shown with Show timestamps; the log opens at its end, as on GitLab, or at the line a link points to, and keeps its place when the phone turns; GitLab's log bar on top of the log, staying in view while it scrolls, with GitLab's icons: "Log timestamps in UTC." (on wider screens, as on GitLab), its search ("Search visible log output": the lines found marked as on GitLab, opening the sections they are in, with how many were found, Scroll to previous and next result, and Enter for the next one; on a phone behind a search button), Show complete raw, Scroll to top and bottom, Wrap lines and Show full screen; Share, Open in browser, Bookmark and Print (dark on white, lines wrapped). A manual job is never started from the app (#171)
- Links to a pipeline (also to its Jobs, Failed jobs and Tests tabs) and to a job or its raw log open in the app, also older links without "/-/"; a job's artifacts and the pipelines list still open in the browser (#171)
- A merge request shows its pipeline, as GitLab's merge request widget: GitLab's status icon, "Merge request pipeline #id passed" (or Merged results, Merge train or plain Pipeline, as GitLab names it), its commit, its branch (for a branch's pipeline) and when it finished, and the test coverage; below, its stages' statuses and its failed jobs (failed ones first, allowed to fail in GitLab's warning colour), opened with a tap. The pipeline opens its page in the app and a failed job its job's page, also when the pipeline ran in a fork. Shown to the roles GitLab shows pipelines to; nothing is run or merged from it (#351)
- A project's merge request list shows each merge request's pipeline status, GitLab's icon beside the comment count, as on GitLab (#351)
- Links to a project's merge request or work item list, a group's epics or work items, and a project's or group's milestones open the list as the link shows it on GitLab: on its tab (Open, Closed, Merged or All), in its sort (Newest, Oldest, Most or Least recently updated, or popularity, which the app's Most and Least commented sort by), with its label, milestone and assignee filters (one label or person, or None) and its search, shown in the side panel and search box as if chosen there. What the app's list can't show (other sorts, author, reviewer and other filters, several labels or assignees) is left out and the list still opens. Links to your dashboard's issues and merge requests (/dashboard/issues, /dashboard/work_items, /dashboard/merge_requests and its Merged and search pages) open My issues and My merge requests, as /issues and /merge_requests links do: Closed (with merged merge requests) when the link shows closed or merged ones, and on the Assigned, Created or Reviews tab when it filters on your own assignee, author or reviewer; their sort stays the one you chose there (#375)

### Changed
- A work item's or merge request's milestone opens the milestone's page: tap the Milestone row, or the milestone's name in "changed milestone to" and "removed milestone" in the activity, as on GitLab; project and group milestones alike (#370)
- In activity feeds, a milestone opened, closed, reopened or deleted shows its title, as on GitLab, without repeating it on a second line, and tapping a project milestone's item or title opens the milestone's page (#370)

### Fixed
- With accounts on two servers that have the same user ID there, or usernames differing only in upper and lower case, the accounts list shows each of them, so switching between them no longer asks to sign in again; an account's picture and name are no longer taken from someone with the same username on another server, nor its profile kept for another account after a quick switch (#374)
- In the merge request, work item and epic lists' side panel, the sort in use stays checked after a filter is changed or the phone is turned, instead of Newest; and the + button stays hidden while a search shows after turning the phone

## [1.6.5] - 2026-12-01

### Added
- Milestones for projects and groups, as on GitLab: a Milestones row on a project's About tab and on a group's page, and milestone links open in the app. The list has Open, Closed and All, search and GitLab's sort orders; each milestone shows its dates, status (Expired, Upcoming, Closed), progress and its work item and merge request counts, and in a group's list the project or group it belongs to (#157, #327)
- A milestone's page, as on GitLab: its status, dates, title, progress, burndown and burnup charts (where GitLab has them) and description, with tabs for its work items (Unstarted, Ongoing, Completed), merge requests, participants and labels; Edit, Close, Reopen, Share, Bookmark (listed in Bookmarks), Promote to group milestone and Delete for the roles GitLab allows (#157, #327)
- Suggested changes in comments on a merge request's changes show as on GitLab: under "Suggested change", the current lines in red with their line numbers in the old column, then the suggested lines in green with theirs in the new column (none when it suggests removing the lines), in the colours of the file's language, in the same code box and font as other code, and in the same look as the code above a comment; in the merge request's comments and beside the lines in a changed file's diff (#368, #355)

### Changed
- Code blocks and inline code in comments, descriptions, Markdown files and READMEs look as on GitLab, in GitLab's light and dark colours: code blocks are coloured, in a box with a thin border, rounded corners and room around the code, a little smaller than the text around them; inline code is slightly smaller too, on a rounded background; both in GitLab's code font, GitLab Mono (#365)
- The comment count in lists (work items, merge requests, commits, files, activity) uses GitLab's comments icon (#363)
- Screens of a project or group show its name as GitLab writes it (e.g. "testG/OctoLab") under their title, as the project's own screen does, also when opened from a link (#157)
- New milestone and Edit milestone have a start date in Settings, beside the due date; both dates can be removed again, and when GitLab refuses to save, its reason shows (#157, #327)
- Issues, merge requests and epics show an "Activity" heading above their comments and history, as on GitLab (#369)
- The code above a comment on a merge request's changes comes from GitLab and shows as on GitLab web: the same lines, up to 16 down to the commented line, from the version the thread was started on, with their old and new line numbers, the colours of the file's language, the changed part of a changed line darker, and the commented lines highlighted; on GitLab before 19.1 the lines are taken from the changes, and a thread still on them says "(latest version)"; it looks as GitLab shows such lines and as "Suggested change" does, in the same code box and font as other code, with two narrow number columns, the +/- and the code, its added and removed lines coloured across the box and long lines scrolling sideways; the file above it shows its whole path, and a long press copies it (#355)
- "Hide replies" in a thread is now "Collapse replies", as on GitLab (#355)

### Fixed
- Descriptions, comments, milestone descriptions and release notes, whatever their length, no longer show a rough version first (with raw parts such as collapsible sections and hidden comments as text) and then jump to the formatted text: a small spinner shows until GitLab's formatted text is ready; issue and epic descriptions are asked for as soon as the page opens, and merge request, issue and epic descriptions come formatted with fewer requests, so there's usually little or no wait. If GitLab can't format the text, the app's own formatting shows instead, without raw collapsible sections or hidden comments (#366)
- Turning the phone between portrait and landscape keeps the screen as it was: descriptions and comments show formatted at once instead of loading again, screens with tabs (merge requests, projects, milestones, lists of merge requests, epics and milestones, the home screens) keep their tabs, the tab that was open and the sort chosen instead of loading them again, and lists stay scrolled where they were (#366)
- The Projects icon (side menu, profiles, search) is the same colour as the icons around it, not paler
- Comments on a changed file show in its diff right away when it's opened from a merge request's or commit's file list, instead of only after pulling to refresh (#368)
- The code shown above a comment on a merge request's changes has its added and removed lines in colour also when the comment is on an unchanged line just after them, as on GitLab, instead of all plain (#368)
- Milestones no longer all show 0 open and 0 closed (#157, #327)
- A project's About tab shows whole at once, with its languages, last commit and file shortcuts, instead of these appearing one by one and pushing the page down (#157)
- A link to a heading in a Markdown file (e.g. CONTRIBUTING.md#some-section) opens the file at that heading instead of at the top, and links to a heading within the file go there, as on GitLab (#364)
- A comment's time shows beside its author also when the author's name is long; a very long name is cut short instead (#355)
- Comments, descriptions and the Markdown preview no longer show an empty gap above a heading they start with (#355)
- Mentions of users and groups (`@name`, `@all`) in comments and descriptions show on GitLab's mention background, as on GitLab, instead of as plain links; tapping one still opens the user or group (#355)
- Text in tables in comments and descriptions is the same size as the text around it, as on GitLab, not slightly larger (#355)
- Code under a comment on a merge request's changes shows its added and removed lines in colour again after a moment without network or a fast scroll, instead of staying plain until the app restarts (#355)
- A merge request's Files tab no longer shows an empty card above its changed files count (#367)
- Expanding a thread's replies no longer shows another comment's table or code under a reply (#355)

## [1.6.4] - 2026-11-29

### Added
- A user's profile picture opens large when tapped, over the profile; tap beside it or Back to close it (#358)
- The issue edit and create screen has every field the issue page shows, empty ones too: status, parent, weight, iteration, dates, health status, time tracking and confidential, where GitLab offers them (#348)

### Changed
- Settings → Clear logs asks before clearing the debug log (#357)
- When GitLab refuses something with a reason, such as a label that already exists, the message gives GitLab's reason (#156)
- Manage labels looks and works like GitLab's: each label with its description, search, and its own screen to create or edit a label with GitLab's colours and a preview (#359)

### Fixed
- Activity → Your projects keeps loading past GitLab's first 20 items as you scroll, from your most active projects (#339)
- Wherever Markdown is shown (README, descriptions, comments, previews), a sideways swipe on a wide code block or table scrolls it at any speed instead of switching tabs (#353)
- Projects with many labels, milestones or members show all of them: filters and an issue's labels, milestone and assignees load more as you scroll and have a search box that asks GitLab, and the project's Labels and Milestones screens load more as you scroll; saving an issue no longer drops labels beyond the first 100, merge request labels show their colours on big projects, and search results show label colours (#354, [GitHub #3](https://github.com/secninjaz/OctoLab/issues/3))
- Profile pictures and logos no longer get mixed up between accounts on different GitLab servers that share a user, project or group number; a logo or picture that couldn't be fetched once is no longer kept missing for good, and when GitLab asks the app to wait, it waits instead of asking again (#356)
- Manage labels → + no longer closes the screen (#156)
- Deleting a label no longer says it failed when it worked, and the list updates (#359)
- The New milestone and Edit milestone screens no longer close the app on opening, saving an edited milestone works, and its due date shows when opened again (#360)
- Editing an issue: removing its milestone works, and saving after turning the screen works (#348)
- Labels use GitLab's own text colour, so e.g. white text on mid blue labels, as on GitLab
- An issue opened from a list shows its status, start date, health status and "Edited by" straight away, not only after a refresh; on a locked issue, Developers can comment and react without refreshing first (#348)

## [1.6.3] - 2026-11-26

### Added
- Settings → What's new shows what changed in each version, and after an update a bar points to it once; F-Droid shows each version's changes too (#347)
- Issue and MR pages follow GitLab's order and show Status, Parent, Weight, Iteration, Dates, Health status and Time tracking when set (#344)

### Changed
- Labels look as on GitLab: pills, and scoped labels like bug::functional in two parts (#341)
- Label references in comments and descriptions look like labels too (#345)
- Under a description, 👍 and 👎 always show, at 0 too, and one tap adds yours (#346)

### Fixed
- Opening a project sends far fewer requests (4 instead of about 16 on gitlab.com), and when GitLab asks to wait, screens show the wait and retry by themselves (#350)
- A collapsible section's title shows next to its ▶, bold, with its content indented when opened (#342)
- Saved profile pictures show at once, without waiting for other pictures' downloads on a slow connection (#343)

## [1.6.2] - 2026-11-19

### Added
- Activity can show only issues, merge requests, comments or pushes, newest or oldest first, with the same filter and sort buttons as To-dos and Starred; remembered per account, and marked with a dot when not the default (#336, [GitHub #7](https://github.com/secninjaz/OctoLab/issues/7))
- Search opens on the kind each account searched last (#337)

### Changed
- Targets Android 15, so F-Droid and Obtainium can install updates without asking (#334)
- Activity opens on Your projects, then Starred, then Your activity, and is named Activity; the tab you last used stays (#335, [GitHub #6](https://github.com/secninjaz/OctoLab/issues/6))
- To-dos and Participating mark their filter button with a dot when it isn't on Pending (#336)

### Fixed
- Search with All shows each kind as soon as GitLab answers it, instead of waiting for the slowest one (#337)
- Back after a search's "Show all" returns to the All results, and switching kind for the same search shows what was already found instead of searching again (#337)

## [1.6.1] - 2026-11-15

### Added
- Project snippet links open in the app, with their files (#324)
- Settings → Recent runs says when Android stopped or held back a background check and why, and how the app's previous run ended; tap it to see every line, and Share logs includes it (#325)

### Fixed
- Notifications: a background check can no longer wait without end on a network that went away and hold back the next ones; after a check couldn't reach a server, it checks again as soon as you're back online, connect a VPN or join Wi-Fi (#325)
- A screen showing a connection error loads again by itself when the network comes back or changes, e.g. once a VPN connects (#326)
- Opening projects and folders on gitlab.com sends far fewer requests, so it runs into "too many requests" much less: file sizes come in one request per folder, and a project is looked up once for all its screens (#333)
- Tapping a merge request comment in Activity opens it in the app at the comment instead of the browser (#328, [GitHub #5](https://github.com/secninjaz/OctoLab/issues/5))
- Reporters can close and reopen work items, as on GitLab; authors can always reopen their own (#329, [GitHub #4](https://github.com/secninjaz/OctoLab/issues/4))
- Filtering issues or merge requests by label, milestone or assignee no longer says the project doesn't exist when the list was opened from a merge request or a link; "No label", "No milestone" and "No assignee" show only those without one (#330, [GitHub #3](https://github.com/secninjaz/OctoLab/issues/3))
- The assignee filter works for merge request lists (#331)
- Links in plain text to a server you're signed in to, such as a project's URL, a profile's website or a commit message, open with the active account instead of asking which one to use (#332)

## [1.6.0] - 2026-11-06

### Added
- Sign in with gitlab.com in your browser (OAuth). The sign-in renews itself, and removing the account in OctoLab revokes it on gitlab.com (#70)
- Epics (GitLab Premium and Ultimate): a group's epics (Open, Closed, All, with search, sorting and dates), and each epic's page with its description, labels, dates, assignees, parent, child items with progress, comments and reactions. Epic links, to-dos and bookmarks open in the app (#312)
- Signing in again to an account that's already added says that it now uses the new sign-in (#317)

### Changed
- Your Projects in Your Activity shows GitLab's own activity across all your projects, as on GitLab web (#315)
- Work items and Merge requests start with the Assigned tab, then Created; the tab you last used stays (#323)
- To-dos and notifications name items as GitLab does, e.g. "Epic &3" and "MR !12" (#312)

### Fixed
- Projects without their own logo show their group's logo in To-dos and notifications (#313)
- After logging out or switching accounts, the next account loads normally, without a "token isn't valid anymore" message (#314)
- Switching between accounts quickly stays within GitLab's limit on requests; Your Projects and Starred activity load with far fewer requests (#315)
- The drawer's account list shows all its rows together (#316)
- The same username on two servers can be added as two accounts (#318)
- The About tab's last commit shows its author's GitLab account and picture, as the Commits tab does (#319)
- Contributors show their GitLab account's picture, found as tapping them finds it (#322)
- Groups: a group opened while the list is still loading opens on the first tap (#320)
- A commit's details (parent, branches, merge requests) show a loading indicator in place instead of appearing later (#321)

## [1.5.4] - 2026-11-03

### Fixed
- The "Get it on Obtainium" link in the README and the release notes showed "Invalid URL" (#310)
- With an expired token, "Log in" returned to the same screen and message; it now asks for a new token for that account and replaces it, keeping the account and its settings (#311)

## [1.5.3] - 2026-11-02

### Added
- "Open GitLab links in OctoLab": on Android 12+, a one-time prompt and a Settings entry take you straight to Android's "Open by default" page (#303)
- Search on Projects and Groups searches within your list; Groups gets the same toolbar as Projects (#309)
- Groups has sort and filter in the side panel like Projects: "Yours and your projects'" or "Owner" (#308)

### Changed
- Projects lists only your projects, with filters that work (Member, Owner, Public, Internal, Private, Sources, Forks), remembered per account; everyone else's are in Explore (#308)
- Groups shows the groups you're in plus your projects' groups, loads faster and is kept while the app is open (#308)
- The side panel shows both the sort and the filter choice; the current filter shows under the title (#308)
- A project shows only what your role allows, as on GitLab web, e.g. no code or merge requests for Guests on private projects (#304)
- Something GitLab refuses or says doesn't exist shows a short message and you stay where you were, also for links from other apps (#304, #308)

### Fixed
- A project failed to open for roles without access to its merge requests or code (#304)
- Links to a subgroup showed "project not found" (#306)
- Opening a path that is neither a user nor a group crashed the app (#307)
- File links you can't open went to the browser (#304)
- Searching Projects searched the whole server (#309)
- The Collaborators link never showed (#304)

## [1.5.1] - 2026-10-23

### Fixed
- A to-do's notification swiped away came back at the next check, until the app was opened (#301)

## [1.5.0] - 2026-10-20

### Added
- Profiles show Personal projects, Contributed projects and, for admins, Member of: the user's groups as an expandable tree with their roles, and a full list with every group expanded (#232, #236, #240)
- Role badges (Owner, Maintainer…) on all project lists; on a profile they show that user's role (#233)
- Explore's tabs list the projects active today, this week, this month or this year, most-starred first, with a new Year tab (#228)
- The account chooser for links shows each account's avatar and name in bold (#229)
- The project screen shows the project's logo (#235)
- Bookmarks for groups, issues, merge requests, commits and snippets; bookmarks open in-app without asking for an account and show users' avatars and groups' and projects' logos (#263, #265)
- Merge requests get a Participating tab; the Participating tabs and notifications for new comments on issues and merge requests you take part in share one definition: created, assigned, reviewing or commented on. The check takes only a few requests, however many projects you're in, and notifications lost to a restart or app update come back (#267, #275)
- The project's About tab shows a languages bar, the last commit, file shortcuts and the created date (#271)
- The commit screen shows the parent, branches, tags and merge requests (#273)
- Items in My Activity open in-app: projects, branches, tags, commits, issues, merge requests and comments (#140)
- Videos fit the screen, with a full-screen button; turning a horizontal video to landscape goes full screen (#259)
- To-dos | Participating: your Participating notifications are kept (up to 1,000 per account) to read, mark as read or delete, with a filter (#280)
- A bell with your unread count; counts on the To-dos tabs, To-dos in the menu and each account; a dot on the account switcher when another account has some (#280, #290)
- Your activity, To-dos and Participating in one timeline-style row with type badges; To-dos and Participating grouped by project (switchable per account), collapsible, with the project bar staying at the top (#287, #288, #290)
- Unsubscribe and Bookmark on to-dos and Participating items (#289)
- Subscribe / Unsubscribe on issues and merge requests; Participating notifications follow your GitLab subscription (#290)
- Images in Markdown files (e.g. README) open in-app (#281)

### Changed
- All project lists use the same rows as Projects (#233)
- Usernames are fixed-width everywhere, and a display name always shows next to its username (#225, #231)
- Commit authors are shown as the GitLab accounts GitLab links them to, with their avatar and a tap to their profile, in commit lists, commit screens and Contributors (#239, #244)
- Collaborators include members through groups (#238)
- Search suggestions are kept per account (#237)
- New screenshots
- Search looks in everything by default, with your own groups, projects, issues and merge requests first, and switching from All to one kind reuses its results (#262, #264, #294)
- Descriptions and comments share one style however they're shown, with GitLab's alerts, task lists, diff lines, code blocks and collapsible sections as on GitLab web (#251, #254)
- The editor preview shows GitLab's own rendering (#266)
- Files open in-app or in an installed app, downloaded with the account and with progress, instead of in the browser (#245)
- Logos have the same corners everywhere; notification logos follow the system's light or dark mode (#246)
- Diffs and +/- counts use GitLab's colours in both themes (#274)
- Commit messages are fixed-width (#273)
- Issue, pull request and merge request templates, the same on GitHub and GitLab (#268)
- The notification check's log names why a check failed (e.g. no connection or a timeout); with debug logging on, background checks are logged too, and the log is kept on the device across restarts (#277)
- Share logs offers a redacted copy, with server addresses, usernames and project paths replaced, or the original; the report templates ask for the redacted one (#278)
- Each screen opens on its last tab for the account, also after a restart (#284)
- Section names, "View more" and tabs in sentence case (#292)
- The project page's heading shows the project's name (#293)
- The branch picker lists the default branch first, then the newest, with default and protected badges (#298)
- A group's Projects and Members show an arrow (#299)
- Described as an unofficial GitLab client; the privacy policy covers what's kept on the device

### Fixed
- Long lines cut off in diffs (#223)
- Markdown files showed ragged line breaks (#224)
- Light theme: near-white text cursor, search icon, find-in-page bar, fast-scroll handle and toolbar controls (#226, #227, #230)
- Group and project logos were sometimes missing or wrong (#234)
- Pull-to-refresh fired while scrolling back up (#241)
- No loading indicator when opening or expanding a group (#242)
- Wide tables and code blocks made the whole description scroll sideways (#248)
- A reply's avatar didn't open its author's profile (#252)
- Sharing a comment shared nothing (#253)
- List bullets were cut off in some comments (#254)
- Replies toggle, reactions and "Edited" overlapped comments with tables or code (#255)
- Comments jumped or flickered on reply toggle and when scrolling back up (#256, #258)
- Switching account briefly failed with 401 Unauthorized (#260)
- A video opened from a repository's files was titled "raw" (#261)
- The branch and tag picker missed branches and tags beyond the first 100 (#269)
- The commit screen listed only the first 100 changed files (#272)
- Every notification check ran twice since 1.3.1, doubling its network use (#277)
- Read to-dos looked unread (#285)
- Unsubscribe on a to-do did nothing (#289)
- GitLab's limit on requests showed "error while parsing GitLab's response" (#294)
- A project's Search code failed or searched all projects; it now searches that project's code (#295)
- Find in page's bar was white with light text on the dark theme (#296)
- Images in Markdown files ignored a set height and had no gap between them (#297)

## [1.4.0] - 2026-10-06

### Added
- One notification per to-do, stacked by project like OctoDroid did. Each shows who caused it (their avatar with the project's logo as a badge), what they did, the title and the comment; tapping it opens the issue or merge request at that comment and marks the to-do done, and "Mark as done" is on every notification. Opening To-dos no longer clears them; each goes once its own to-do is done, tapped or swiped away (#178)

### Changed
- README: OctoLab is now in F-Droid; added the "Get it on F-Droid" badge and link as the first install option (#207)
- The F-Droid summary reads "GitLab client for Android", so searching F-Droid for "gitlab client" finds OctoLab (#218)

### Fixed
- Crash on large issues with many images: "Canvas: trying to use a recycled bitmap" (#208)
- Tapping one of GitLab's own to-dos, e.g. "Duo Core access granted", crashed the app; to-dos with nothing to open now say so (#212)
- "Add reaction" on comments in a thread showed the reactions without their icons (#209)
- The search bar's clear (X) icon was white on the light theme (#211)
- The comment opened from a notification or to-do is highlighted again (#215)

## [1.3.9] - 2026-10-03

### Added
- Resolve and unresolve comment threads from a comment's menu, in issues and merge requests (#206)
- Issues closed by a merge request show "closed with merge request fmd-server!44 (merged)", linked to the MR, like GitLab web (#200)
- "Compare with previous version" on a merge request opens that version's changes directly on the commit screen, titled "Version 6 compared with version 5", with its commits listed (#198)

### Changed
- Comments, system notes and descriptions show GitLab's own stored rendering, as GitLab web does, so references stay linked (also to renamed or moved projects), and no rendering request is made per comment (#199)
- Merge requests are numbered with "!" instead of "#", like GitLab (#204)

### Fixed
- Lighter loading of issues and merge requests: images and video thumbnails load when they come into view, video frames are read one at a time, and photos use half the memory. This addresses slowdowns of the whole phone on issues with many images and videos (#202)
- "Compare with previous version" froze on versions with thousands of commits, e.g. after a rebase (#198)
- Links to issues, merge requests and commits weren't clickable on issues of moved or renamed projects, and tables in issue and MR descriptions showed as plain text (#199)
- Issue and MR screens opened from a link to a moved project showed its old name; they now show the current one (#205)
- Old-style links without "/-/" (e.g. gitlab.com/Nulide/findmydevice/issues/216) opened as a project and showed 404 (#203)
- User profiles showed at most 5 repositories; they now show the real count (#201)

## [1.3.8] - 2026-10-01

### Added
- Timeline looks like GitLab web: comments in cards, resolved threads collapsed to their first note with "N replies · Last reply by…", "Resolved by…", diff threads with the file and code lines they're about, and quotes that stand out (#179)
- Label, milestone and state changes show in the timeline, with coloured label chips (#180)
- Attachments open in-app with your account, never needing a browser login: images in a viewer with pinch-zoom, videos and audio in a player, text files as text, and other files handed to an installed app (#190)
- Videos in comments show a thumbnail of their first frame with a play button (#191)
- Edited comments and issue descriptions read "Edited 2 days ago by Jay B", like GitLab web (#151)
- Wiki page links open in-app, showing GitLab's rendered page (#170)
- "Compare with previous version" on an MR opens that version's diff, and the Files tab shows real line counts (#184)

### Changed
- People are shown by their display name everywhere, like GitLab web; the issue/MR header and user profile add the @username in smaller, faded text, and "Member since" is a date (#194, #195)
- Issue lists, counts and empty states say "work items", like the navigation drawer (#196)

### Fixed
- Scrolling an issue or MR no longer makes comments jump as they render, and the scrollbar keeps its size (#152)
- Tapping an image or video opened it as a project and failed with "404 Project Not Found" (#190)
- Opening an issue with long comments could freeze the app (#186)
- Issues with videos hung, ran out of memory and crashed when a link was tapped (#187)
- Crash opening issues or MRs whose labels use a short colour code such as #efe (#185)
- Notification project logos were looked up on the active account's instance instead of the notification's (#182)
- Comments with a table showed as a white box in the card, and descriptions with a table ran to the screen edges (#192)
- Bot users showed as "****" in comments, system notes, label changes and activity (#193)
- Issue and commit references (#N, commit SHAs) in comments and system notes were plain text when the issue was opened from the Work items or merge request list, and the commit in "closed via commit" wasn't a link (#197)

## [1.3.7] - 2026-09-28

### Added
- Comment threads on issues and MRs: replies are shown indented under the comment they belong to, and "Reply" on any comment of a thread posts into that thread (#123)
- Login dialog links to the instance's personal access token page with the required `api` and `read_user` scopes pre-filled (#169)
- Groups: a group screen with the group's projects, members and subgroups; group namespaces (owner taps, Back navigation, links, a user's groups) now open as groups instead of failing as users (#103, #111)
- Group tree like GitLab web on the group screen and a new Groups drawer entry: expandable subgroups and projects with GitLab's icons, visibility, your role (including inherited), and the group's projects at any depth; Up from a subgroup goes to its parent group (#172)
- Groups can be sorted by name (default) or last activity, and the choice is remembered (#175)
- Reactions on commit comments (via GraphQL; GitLab's REST API has no award-emoji endpoint for commit notes), matching issue/MR comment behaviour (#159)
- Internal and public repos show GitLab's own visibility icons (shield, globe) in the repo list and overview (#145)

### Changed
- GitLab's own icons for projects, work items, snippets and to-dos across the app; drawer labels now read Projects, Groups, Work items, Merge requests and Snippets (#172)

### Fixed
- Links for another instance you are logged in to now open in-app with the matching account — switching automatically for one match, or asking when several match — both from other apps and when tapped inside the app, instead of opening in the browser (#163)
- Pressing Back after a link switched accounts reloaded the previous screen with the wrong account (404); the previous screen's account is now restored (#163)
- Manual account switching from the drawer did nothing once display names were shown as "Name (@login)" (#161)
- Account display names are cached, and avatars for accounts on other instances load correctly
- Fast scrolling on issues/MRs showed reactions from other comments; reactions now load with the timeline in one GraphQL query instead of per row (#162)
- Internal and public repos no longer show the private-repo lock icon (#145)
- Fresh installs no longer create an empty legacy keystore file
- System notes (e.g. "added N commits") showed raw HTML and markdown; they are now rendered like on GitLab web, with lists, links and linked commit SHAs (#165)
- Notifications failed to load, in the app and in the background, whenever a to-do pointed at a commit (e.g. a mention in a commit comment); commit to-dos now load and open the commit (#166)
- Hooray reactions were posted but never shown in the app; they now show, with GitLab's 🎉 party-popper icon instead of a cake (#167)
- System notification icons used the namespace's initial instead of the project's, unlike To-dos; all project logos now come from one shared helper, and user profiles show group logos (#176)
- Token login accepted any text and failed silently; tokens are now format-checked, a failed login explains why (rejected, missing scopes, unreachable instance) and keeps the dialog open, and the instance URL is restored (#168)

## [1.3.6] - 2026-09-21

### Security
- GitLab access tokens now stored Keystore-encrypted (AES/GCM), replacing plaintext SharedPreferences that were also a backup candidate
- Backup and device-transfer scope corrected to an explicit allowlist (only named files are ever eligible)
- `WRITE_EXTERNAL_STORAGE` scoped to API ≤28 — a no-op on modern targetSdk, still declared unconditionally before
- F-Droid store listing now explains the `REQUEST_INSTALL_PACKAGES` permission
- Legacy `gh4a`-era internal file names (SharedPreferences, SQLite database, encrypted token store) renamed to match the app's actual package, with upgrade migrations so existing installs don't lose settings or get logged out

### Fixed
- Square project logos no longer padded inside their frame — extended to logos of any aspect ratio and the initials-tile placeholder, both now keep a consistent hairline inset instead of rendering flush or shrunk (#158)
- Pre-login welcome screen now properly adapts to light/dark theme instead of always rendering with a dark backdrop
- Login button has a visible border instead of blending into its background
- Notification project icons no longer blank for projects without an uploaded avatar — reuse the same resolution used in-app, including inherited group logos, falling back to the colored initials tile (#160)
- Notification status-bar icon was invisible on all themes (regressed by an August theme-audit commit that swapped its fixed white fill for a theme-relative attribute status-bar icons don't resolve)

## [1.3.5] - 2026-08-26

### Fixed
- Root-relative image paths (`src="/logo.svg"`) in markdown files opened from the Files section were 404ing instead of loading
- External image URLs in issue/MR descriptions and comments now load instead of getting stuck on the loading placeholder forever (#150)
- Project/group avatars now render as rounded-square consistently — the real logo image, the initials placeholder, and the row's background frame all agree (#158)
- Avatar initials-tile palette (background and text) now matches GitLab's own identicon colours instead of an ad-hoc Material palette, WCAG AA verified in both themes (#158)

### Added
- `verify:reproducible` CI job, gates release on it (#64)

### Changed
- F-Droid store listing metadata (title, description, icon, screenshots) replaced with real OctoLab content — was unedited OctoDroid/gh4a placeholder content (#57)

## [1.3.4] - 2026-08-18

### Fixed
- WCAG AA colour contrast across the full light theme — toolbar, badges, tabs, diff viewer, dialogs, popup menus, markdown editor (#146, #147, #148)
- WCAG AA dark theme — Pajamas dark colour palette applied throughout, matching the light-theme rework (#153)
- MR closed-without-merge now uses a distinct red, separate from issue-closed blue
- Light-theme surface restored to v1.3.3's warmer off-white (#FFFFF5) — higher contrast than the interim #F0F0F5 — and applied consistently to the nav drawer and toolbar/nav grey, which had drifted to a mismatched cooler tone
- Notification channel is now created at app startup instead of only from the settings toggle's change listener, which never fired for installs that never touched the toggle (notifications default to enabled) — the channel was never registered, so the OS silently dropped every notification even though the worker reported success
- In-app to-do list no longer drops the author's name for the "marked as to-do" action

## [1.3.3] - 2026-08-14

### Fixed
- Project visibility now shown for all visibility states (Private / Internal / Public) in My Repos, Stars, Bookmarks, and the repo detail view — previously only Private was labelled (#145)

### Changed
- README hyperlinks in dark theme now use a lighter sky blue (#9dc7f1) for better contrast; light theme retains the original blue (#4183C4)

## [1.3.2] - 2026-08-13

### Added
- Project and group avatars now shown in My Repos and Stars lists — falls back to parent group avatar when the project has no avatar set; group avatar fetched via authenticated API endpoint (#141)

### Fixed
- Group avatars with white or light-coloured logos are now visible in light theme — subtle oval background provides contrast without a visible border (#141)
- Group/project logos no longer cropped at corners — rendered as rounded rectangle (20% radius) instead of full circle; non-square logos are padded to a square canvas to prevent centre-crop clipping; disk-cache path now applies the same treatment as the network path (#141)
- Editing an issue now pre-populates existing assignees, labels, and milestone instead of starting blank (#142)

## [1.3.1] - 2026-08-10

### Added
- Settings → Notification Worker: new "Recent runs" log showing the last 20 worker executions with timestamps and outcomes (OK / FAILED with error type) (#128)

### Fixed
- Tapping a to-do notification now scrolls to the specific comment that triggered it for both issues and MRs; MR notes are now fully paginated so scroll works regardless of comment count (#102)
- Repo sub-sections (Contributors, Files, Forks, Stars, etc.) and deep links now work for repositories nested more than two groups deep and for repos with spaces in the display name (#125)
- Deep links for the configured GitLab instance now open in-app for repos at any group nesting depth (#127)
- Account avatars are now shown from disk cache when the network is unreachable, for both active and inactive accounts in the side panel (#143)
- Notification workers no longer conflict when multiple app variants (debug, internal, release) are installed on the same device — each variant now uses a unique WorkManager tag (#128)
- Worker "Last synced" time now reflects every successful API poll, not only polls that found new notifications (#128)

## [1.3.0] - 2026-08-06

### Added
- Avatar disk cache: all user, email-based, and project avatars are persisted to disk on first load and shown instantly on subsequent app starts — no more initials flash. Background network fetch runs every session and crossfades only when the avatar has actually changed. All disk I/O is off the main thread.

### Fixed
- Reaction popup and three-dot Add/Remove reaction menu now load correctly when a reaction type has more than one reactor — a null `createdAt` comparator caused a crash that silently dismissed the popup (#121)
- Reaction chips now highlight with accent colour when the current user has reacted, both on issues and MR comments; chip state updates correctly after add/remove without requiring a refresh (#120)
- MR detail view reaction popup and chip tinting now work correctly — the MR body was fetching from the issue award emoji endpoint instead of the MR endpoint (#122)
- Account switcher side panel now shows avatars for all accounts on app start, not only the most recently active one — avatar URL is persisted on login and used for background fetch (#126)
- Repo > Merge Requests no longer returns HTTP 400 — project-level MR list now uses the correct `/projects/:id/merge_requests` endpoint; "merged" state tab works correctly (#124)
- Contributors, Collaborators, Wiki, Releases, Forks, Stars, and Files sections no longer return 404 for repositories nested more than one group deep — owner is now derived from `path_with_namespace` split on the last slash, works at any nesting depth (#125)

## [1.2.9] - 2026-08-03

### Fixed
- Notification "Mark as read" action button on a project's system notification now dismisses only that project's card — previously `cancelAll()` was called, removing every other project's notification from the shade simultaneously. Dismissing the group summary still clears all children.
- Mentioned and Participating tabs pagination restored in both My Issues and My MRs — pagination was disabled as a workaround for duplicate-item regression in v1.2.7. Fixed properly with a per-load `ConcurrentHashSet` that filters cross-page duplicates before they reach the list.

## [1.2.8] - 2026-08-03

### Fixed
- MR label colours in the Mentioned and Participating list tabs now show correctly — the enrichment was calling the issues endpoint with MR iids (silently ignored); switched to fetching all project labels and matching by name, consistent with the MR detail view fix in v1.2.7
- Bookmarks now scoped per account — all bookmarks were stored in a shared table with no account column, causing every account to see every other account's bookmarks; added `account` column (DB v5) and filter all read/write/check operations to the active login
- Tapping the project avatar or project name in the to-do list now opens the correct repository — the avatar was tagged with a `GitLabUser` stub using the project path as username, causing `UserActivity` to open and return a 404; fixed by tagging the avatar with `GitLabProject` and routing to `RepositoryActivity`

## [1.2.7] - 2026-08-03

### Added
- MR detail view: Reviewers section in the issue header, matching the Assignees row style — shows avatar, username, tappable to open profile
- Settings → Notification Worker section (visible when notifications are enabled): shows live worker state, last sync time, and a Sync Now button for immediate background poll

### Fixed
- Crash when opening the To-do list on gitlab.com accounts: relative avatar URLs (e.g. `/uploads/...`) now have the instance base URL prepended before being passed to OkHttp
- Project/group avatars: when a project has no avatar set, the app now walks up the namespace hierarchy (parent group → grandparent → root) until an avatar is found; initials shown only if nothing is set anywhere in the chain
- MR detail view: label colours now show correctly — the single-MR endpoint ignores `with_labels_details`; fixed by fetching project labels separately and matching by name
- MR detail view: labels, milestone, assignees, and reviewers were missing because the stub issue built in `newInstance` did not copy those fields from the MR
- Mentioned / Participating tabs: duplicate items appeared on scroll when pagination fired; fixed by increasing per-page to 100 and disabling pagination for these tabs (4 parallel calls × 100 already covers realistic mention volumes)
- Hint/placeholder text colour: unified to `#888888` for both light and dark themes, applied globally via `AppTheme` and `HeaderTheme`
- Issue creation form hint colour: `HeaderTheme` (used by the title input) now inherits `theme_hint` and `OctoLab.TextInputLayout` style so changes propagate from a single token
- Error text and icon colour in form fields: Material's default pinkish-purple replaced with `#C62828` (light) / `#FF5252` (dark), legible on both backgrounds

## [1.2.6] - 2026-07-31

### Fixed
- To-do list: items now correctly grouped under their own project header regardless of API sort order; items from Project A no longer appear under Project B's header
- To-do list: project avatars now load in header rows (fetched via `GET /projects/{id}` since Todos API omits `avatar_url`)
- @mention suggestions no longer show duplicate users — same person participating N times now appears only once (fixed `GitLabUser.equals`/`hashCode`)
- Markdown editor Preview tab background now matches app warm-white theme (`#FFFFF5`) instead of pure white (`#fafafa`)
- Placeholder/hint text colours: solid `#666666` (light) / `#AAAAAA` (dark) replace opacity-based values that were barely distinguishable from Material defaults
- MR label colours now show correctly in My MRs list and MR detail views (`with_labels_details=true` on MR endpoints)
- Commit comments: system notes (mentions, cross-references) now render as compact update rows matching the issue timeline style, instead of full comment rows

## [1.2.5] - 2026-07-30

### Fixed
- Notifications now enabled by default for every account from the moment login completes
- Notifications are polled for ALL logged-in accounts independently, each using their own token and instance URL
- Per-account notification seen/check timestamps — opening the notifications tab dismisses alerts for the active account only
- Tapping a notification from a different account now switches to that account before opening the notifications tab
- OctoLab monochrome icon replaces the OctoDroid octopus in the status bar; icon scaled 1.4× to fill the 24 dp slot
- Project avatar shown as the large icon in the notification card (fetched via `/projects/{id}` since Todos API omits it)
- Notification re-triggering on every app open fixed: `markNotificationsAsSeen` now updates per-account timestamps
- Notification action names are now natural English ("mentioned you", "assigned you", "requested your review", etc.)
- "Mark as read" action button added to each notification card
- `@mention` and `#reference` links in issue/MR bodies were silently non-clickable — `LinkSpan.onClick` cast directly to `FragmentActivity` which fails when views are inflated inside a `ContextThemeWrapper`; fixed by walking the wrapper chain
- After opening any MR, `@mentions` and `#refs` in all subsequent issue views also stopped rendering as links — `PullRequestConversationFragment` was writing an empty/wrong `currentProjectPath` globally, breaking the Phase 2 Markdown API context; fixed by passing the correct owner/repo from `PullRequestActivity`
- README hyperlinks in the WebView now render without underlines

## [1.2.4] - 2026-07-29

### Fixed
- Commit comments: cross-reference updates ("mentioned in issue #N") now render as minimal update rows (no avatar, no menu) matching the issue timeline style — previously showed as regular comment rows
- Commit comments: switched from `/comments` to `/discussions` API so the `system` flag is available; the old endpoint always returned `system=null`
- Commit comments: removed spurious edit-timestamp pencil icon (commits cannot be edited)
- Issue label colours now show in the issue list, detail view, and all My Issues tabs (Created, Assigned, Mentioned, Participating)
- Todos API and other endpoints always return labels as plain strings; added a Moshi adapter that handles both string and object label arrays so parsing no longer crashes
- Detail view label colours: the single-issue endpoint ignores `with_labels_details`; switched to the list endpoint with `iids[]` filter which does honour it
- Back-navigation crash from detailed issue: `GitLabLabel` Parcelable wrote null `Integer` fields without a null guard, causing NPE when Android saved instance state; fixed with `-1` sentinel
- Mentioned/Participating tabs: label colours now enriched after loading from Todos API by batch-fetching issues per project with `with_labels_details=true`

## [1.2.3] - 2026-07-28

### Fixed
- Commits now open correctly — fixed `NullPointerException` in `CommitActivity` when SHA was missing from the intent (caused the activity to crash and return to the previous screen)
- Commit link regex in Your Activity now correctly handles projects under nested groups (e.g. `group/subgroup/project`)
- Commit list item tap now passes the project ID directly so the activity skips the redundant project-path API lookup
- Commit list uses the URL-safe `path` field (not the display `name`) so project lookup works even when the project name contains capital letters
- Fixed `NullPointerException` crash in `CommitFragment.fillStatsFromDiffs` when diffs loaded before the fragment view was created — deferred to `onViewCreated`
- Commit author avatars now load correctly — GitLab commits API does not return a user object, so avatars are resolved by author email via `GET /users?search=email` (returns the actual uploaded profile picture) with Gravatar as fallback
- `/api/v4/avatar?email=` replaced with users search API for email-based avatar lookups — the avatar endpoint on self-hosted instances ignores uploaded profile pictures and always returns Gravatar
- Commit author avatar tap now opens the correct user profile — the resolved `GitLabUser` (id + username) is cached when the avatar loads; navigation uses the real user ID directly, avoiding the `searchUsers` crash that occurred when email was passed as username
- Comment posted on a commit now appears immediately in the app without requiring a manual refresh

## [1.2.2] - 2026-07-28

### Fixed
- Your Activity: fixed crash parsing GitLab event responses where `noteable_id` is null — added Moshi null→0 adapter for primitive `long` fields

## [1.2.1] - 2026-07-28

### Fixed
- MR Discussion: comments now post correctly via MR notes API (was using Issue notes API)
- MR Discussion: emoji reactions on MR body and comments now use MR award emoji endpoints
- My MRs → Show Closed: now includes merged MRs (state=merged) alongside rejected ones (state=closed) for Created, Assigned, and Reviews tabs

## [1.2.0] - 2026-07-28

### Added
- My MRs: Created / Assigned / Reviews / Mentioned tabs with proper pagination
- Reviews tab — `scope=reviews_for_me` for MRs where you are assigned as reviewer
- Mentioned tab for MRs — Todos API (`type=MergeRequest`, pending + done)
- MR items display `!` prefix (e.g. `!32`) in both home feed and My MRs lists

### Fixed
- MRs now open correctly — fixed `ClassCastException` (`PullRequestBranchInfoView` vs `MergeRequestBranchInfoView` in layout)
- Fixed `Fragment already added` crash when `invalidateTabs()` was called twice during MR load
- RxJava `UndeliverableException` no longer crashes the app when a network call completes after navigating away
- Repository names in home feed now show correct capitalisation and `namespace/project` format

## [1.1.9] - 2026-07-27

### Fixed
- TextInputLayout hint/placeholder colour: added `OctoLab.TextInputLayout` style with explicit `hintTextColor` so Material reads the correct colour
- Repository names in notification/to-do headers now use proper capitalisation (`nameWithNamespace` field)
- Markdown link underlines removed globally

### Changed
- Markdown links no longer show underlines app-wide

## [1.1.8] - 2026-07-27

### Added
- Settings → Debug: in-app log collector. Captures API calls (URLs with tokens stripped) and errors in a 500-entry ring buffer. Share via Android share sheet or clear at any time. Disabled by default.

### Fixed
- My Issues → Mentioned tab: now fetches both `mentioned` and `directly_addressed` todo actions; properly paginated and sorted by most recent notification date
- My Issues → Participating tab: fetches all todo action types; properly paginated and deduplicated by issue id
- Placeholder/hint text colour now follows the theme (Material `TextInputLayout` hint colour fixed via `colorOnSurface`)
- My Repositories: default sort order changed to most recently pushed first
- Notification/To-do row timestamp now always right-aligned; issue row username+timestamp row fills full width

### Changed
- `PRIVACY.md` (renamed from `Privacy.md`): clarifies that OctoLab has no backend servers and all communication is directly device-to-GitLab
- README: added Privacy section and badge

## [1.1.7] - 2026-07-24

### Fixed
- Light theme: CardView and notification/to-do row backgrounds now match the warm-white tone (#FFFFF5) via theme_surface instead of hardcoded library white
- Navigation drawer: Repositories icon now adapts correctly to light and dark themes (was two completely different icons with hardcoded fill colours)
- Comment reactions: emoji counts now load automatically from the award emoji API when an issue/MR is opened, and are cached so they survive navigation back and RecyclerView rebinds
- Debug APK signing: all CI debug builds now use the release keystore so Obtainium updates install without signature conflict

## [1.1.6] - 2026-07-24

### Fixed
- Light/Day theme: warm-white tone (#FFFFF5) applied globally to window background, card surfaces, and toolbar controls; primary text changed from pure black to soft dark (#222222)
- Dark/Night theme: surfaces and drawer remained dark; previous attempt leaked light values into night mode causing a crash on launch
- To-do list: repository section headers now display names in their actual capitalisation instead of ALL CAPS

### Changed
- Signed internal release APK now named `OctoLab-vX.X.X-internal-release.apk` for clarity
- Debug APK versionCode uses CI pipeline ID to guarantee chronological installs across builds
- Both Obtainium tracking links (internal-release and debug) now appear in every release description

## [1.1.5] - 2026-07-21

### Fixed
- Obtainium links in GitLab releases: replaced broken base64 format with correct URL-encoded JSON config including GitLab source override and architecture auto-detection
- Obtainium version tracking: stable release link uses `versionExtractionRegEx` matching only stable tags; debug link matches only test tags — each now tracks its own release type independently

### Changed
- CI: Test tags (`v*.*.*-*`) now automatically upload the debug APK and create a GitLab release without any manual steps
- CI: `security:gate` and `publish:github` now only trigger on stable tags (`v*.*.*`), no longer failing on test tags
- CI: `versionName` in `build.gradle` is stamped from the tag before building so the installed app version always matches the release tag

## [1.1.4] - 2026-07-20

### Fixed
- User profiles: repository count showed 0 for other users; now updated from actual loaded project data
- User profiles: activity section only loaded ~25 items and did not paginate; fixed by reading `X-Next-Page` response header
- User profiles: snippets row is now hidden for other users (GitLab has no API to list another user's snippets)
- User profiles: own snippets screen now correctly calls `GET /snippets` instead of a non-existent user-scoped endpoint
- File browser: file sizes showed 0B; now fetched via `HEAD /repository/files/:path` reading the `X-Gitlab-Size` header
- Avatar loading: added 3-tier fallback (direct URL → GitLab Avatar API → Gravatar MD5); removed broken bitmap decode that returned null silently when image dimensions were smaller than the max size threshold
- User lookup: profile loads now use numeric user ID directly; falls back to username search on 404
- Light theme: list backgrounds changed from pure white (#ffffff) to off-white (#F8F8F8)
- Privacy policy: removed all OctoDroid/GitHub references; updated to reflect OctoLab PAT-based GitLab authentication

## [1.1.3] - 2026-07-20

### Fixed
- Multi-account switching: community (release) build was incorrectly logging out both accounts when switching between self-hosted and gitlab.com. Root cause: R8/ProGuard was optimising methods in Gl4Application that manage per-account instance URL state. Added explicit ProGuard keep rules.

