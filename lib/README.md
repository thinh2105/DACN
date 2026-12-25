# MySQL Connector/J

`mysql-connector-j-9.7.0.jar` is the official MySQL JDBC driver, downloaded from
[Maven Central](https://repo.maven.apache.org/maven2/com/mysql/mysql-connector-j/9.7.0/).
Its SHA-256 was checked against the checksum distributed in that repository.

Connector/J 9.7.0 supports MySQL Server 8.0 and later, according to the
[official release notes](https://dev.mysql.com/doc/relnotes/connector-j/en/news-9-7-0.html).
Project code uses the JDBC API only; X DevAPI dependencies are not needed.

License and notices are included inside the driver JAR under `META-INF/`.
NetBeans references this JAR in `nbproject/project.properties`;
`build.ps1` copies it into `dist/lib/` and sets the JAR manifest class path.

## ZXing Core

`zxing-core-3.5.4.jar` generates VietQR images locally. The Apache 2.0 licensed
library is from [Maven Central](https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.4/).
NetBeans and `build.ps1` bundle it beside Connector/J.
