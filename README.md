# JuxPdfViewer

**A complete PDF viewer for JavaFX, in one node.**

![JuxPdfViewer with the thumbnails panel open](docs/screenshots/viewer-light.png)

Drop `JuxPdfViewer` into a window and you have a full reader: pages, zoom, search, thumbnails, bookmarks, printing.
No Swing bridge, no AWT, no web view, no native viewer to install. It runs on [jux-pdf](https://xssit.com/apps/jux-pdf),
a PDF engine written in Java, and the whole program is pure JavaFX.

```java
JuxPdfViewer viewer = new JuxPdfViewer();
stage.setScene(new Scene(viewer, 1200, 820));
stage.show();
viewer.open(Path.of("report.pdf"));
```

That is the whole integration. The toolbar, side panels, search bar, password prompt, settings and print dialog all
live inside the control.

---

## Install

The viewer and its engine come from the public xssit.com Maven repository. No account or token is needed.

**Gradle**

```groovy
plugins {
    id 'application'
    id 'org.openjfx.javafxplugin' version '0.1.0'
}

repositories {
    mavenCentral()
    maven { url = 'https://xssit.com/maven' }
}

javafx {
    version = '27'
    modules = ['javafx.controls']
}

dependencies {
    implementation 'it.xss:jux-pdf-viewer:1.0.3'
}
```

The JavaFX plugin adds the JavaFX jars for the machine that builds, on Windows, macOS or Linux.

**Maven**

```xml
<repositories>
    <repository>
        <id>xssit</id>
        <url>https://xssit.com/maven</url>
    </repository>
</repositories>

<dependencies>
    <dependency>
        <groupId>it.xss</groupId>
        <artifactId>jux-pdf-viewer</artifactId>
        <version>1.0.3</version>
    </dependency>
</dependencies>
```

Maven picks the JavaFX jars for the operating system on its own. jux-pdf-free comes with the viewer in both cases.

Then, in your module:

```java
module my.app {
    requires xss.it.juxviewer;
}
```

`javafx.controls` comes with it.

## Screenshots

| Dark theme, bookmarks and search | Two-page spreads |
|---|---|
| ![Dark theme with the bookmarks panel and search hits highlighted](docs/screenshots/viewer-dark-search.png) | ![Two pages side by side](docs/screenshots/viewer-spread.png) |

| Print dialog with a live preview |
|---|
| ![The print dialog with a preview of the first sheet](docs/screenshots/print-dialog.png) |

## What it does

| | |
|---|---|
| **Reading** | Continuous scrolling or one page at a time, single pages or two-page spreads (with or without a cover), rotation |
| **Zoom** | Fit width, fit page, or any zoom from the toolbar, the keyboard or Ctrl+wheel, anchored under the pointer |
| **Text** | Select, copy, select all; a hand tool for dragging the page around |
| **Search** | Match case and whole words, every hit highlighted, next and previous, runs in the background on long books |
| **Navigation** | Page field, first, previous, next and last; links inside the document and out to the web |
| **Side panels** | Thumbnails in up to 12 columns, bookmarks, layers you can show or hide, attachments you can save |
| **Document** | Properties card (title, author, dates, page size, PDF version, permissions), password-protected files |
| **Printing** | Its own print dialog with a live preview of every sheet, or the system dialog |
| **Look** | Light, dark or follow the system; any accent colour; English and Spanish |

It never edits a PDF. Nothing in the viewer writes to a file, so a document you open is never changed.

## Built to stay out of your way

- **Fast on big files.** Pages render on background threads, only the ones on screen, at the screen's own
  density. A 600-page book opens and scrolls without waiting.
- **The file stays free.** The viewer reads the file once and lets it go, so other programs can still move, rename
  or replace it while it's open.
- **Contained styling.** The control's stylesheet applies only to the control, its menus and its tooltips. Your own
  screens are untouched, and your stylesheet overrides any of its rules.
- **Clean shutdown.** Every thread the viewer starts is a daemon, so your program exits when you close it.
- **Clean module.** One exported package, `xss.it.juxviewer`. Everything else is internal and sealed by
  `module-info`.

## Configure it

Everything a host can change is a JavaFX property, so it can be set, bound or listened to.

```java
viewer.setTheme(ViewerTheme.DARK);
viewer.setLocale(Locale.of("es"));
viewer.setSidePanel(SidePanel.THUMBNAILS);
viewer.setPageMode(PageMode.SINGLE);
viewer.setSpread(Spread.COVER);

viewer.setOnOpenLink(uri -> getHostServices().showDocument(uri));
viewer.setOnError(e -> log.warn("Could not open {}: {}", e.file(), e.reason()));

stage.titleProperty().bind(viewer.documentInfoProperty()
        .map(info -> info.name() + " - My App").orElse("My App"));
```

Read the state as properties too: `currentPage`, `pageCount`, `zoom`, `zoomMode`, `loading`, `hasSelection`,
`matchCount`, `currentMatch`, `searching`, `printing`. And drive it from your own buttons if you hide the toolbar:
`nextPage()`, `fitWidth()`, `rotateClockwise()`, `search(...)`, `print()`, `showProperties()`, `showSettings()`.

### Style it from CSS

```css
.jux-pdf-viewer {
    -jux-accent-color: #e11d48;
    -jux-canvas-color: #1e1e1e;
    -jux-toolbar-visible: true;
    -jux-print-button-visible: false;
    -jux-sidebar-width: 280;
}
```

| Property | |
|---|---|
| `-jux-toolbar-visible`, `-jux-rail-visible` | Show or hide the toolbar and the side rail |
| `-jux-open-button-visible`, `-jux-print-button-visible` | Show or hide the open and print buttons |
| `-jux-sidebar-width`, `-jux-thumbnail-scale` | Side panel width and thumbnail size |
| `-jux-accent-color`, `-jux-canvas-color` | Accent colour and the backdrop behind the pages |
| `-jux-selection-color`, `-jux-match-color`, `-jux-current-match-color` | Text selection and search highlights |

The dark theme sets the `:dark` pseudo-class on the control, so your rules can follow it.

## Build from source

Requirements: **JDK 25**. Gradle comes with the project.

```
gradlew build                                compile, check, test
gradlew :demo:run                            the demo window
gradlew :demo:run --args="C:/path/file.pdf"  open a file at start
```

The engine, `it.xss:jux-pdf-free`, comes from the public repository at `https://xssit.com/maven`. No account or token
is needed.

## Licence

JuxPdfViewer is the property of XTREME SOFTWARE SOLUTIONS and is not sold.

- **Free for personal, non-commercial use** by one individual.
- **Free for any use, commercial included**, if you hold a paid jux-pdf Commercial Licence. Get one at
  [xssit.com/apps/jux-pdf](https://xssit.com/apps/jux-pdf).

A company, or anyone earning money from what they build, needs the jux-pdf licence. The summary is in
[LICENSE.md](LICENSE.md) and the full terms are in [legal/LICENSE-PERSONAL.md](legal/LICENSE-PERSONAL.md).
Questions: contact@xssit.com.
