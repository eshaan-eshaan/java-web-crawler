# JSP and Servlet web interface

A server-rendered web front end for the Java Web Crawler. It reads the crawl data that the main
application stored in PostgreSQL and shows it with JSP pages. It only reads: it never starts or
changes a crawl.

## Run

Double-click `run.bat`. It starts the database, builds the project the first time, runs an
embedded Apache Tomcat and opens <http://localhost:8095/crawler/>. The demo account is in
`src/main/webapp/WEB-INF/web.xml`. After changing the code run `run.bat rebuild`.

## Structure

| Part | Files |
|---|---|
| Controllers (Servlets) | `web/LoginServlet`, `LogoutServlet`, `DashboardServlet`, `JobServlet`, `PageViewServlet`, `SearchServlet`, `InfoServlet` |
| Filter and listener | `web/AuthFilter`, `AppListener` |
| Data access (JDBC) | `dao/Database`, `CrawlJobDao`, `PageDao` |
| JavaBeans | `model/` |
| Views (JSP + JSTL) | `src/main/webapp/WEB-INF/views/` |

`mvn package` also produces `target/crawler-jsp.war` for an installed Tomcat.
