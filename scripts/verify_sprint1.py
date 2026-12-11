from pathlib import Path
import sqlite3

ROOT = Path(__file__).resolve().parents[1]
def read(p): return (ROOT / p).read_text(encoding="utf-8")

def test_files():
    required = ["settings.gradle.kts", "app/build.gradle.kts",
      "app/src/main/AndroidManifest.xml",
      "app/src/main/java/ai/nexus/local/MainActivity.kt",
      "app/src/main/java/ai/nexus/local/data/NexusDatabase.kt",
      "app/src/main/java/ai/nexus/local/model/ModelProvider.kt",
      "app/src/test/java/ai/nexus/local/TaskTransitionsTest.kt"]
    assert all((ROOT / p).is_file() for p in required)

def test_offline_manifest():
    manifest = read("app/src/main/AndroidManifest.xml")
    assert "android.permission.INTERNET" not in manifest
    assert "android.permission.ACCESS_NETWORK_STATE" not in manifest

def test_room_contract():
    db = read("app/src/main/java/ai/nexus/local/data/NexusDatabase.kt")
    msg = read("app/src/main/java/ai/nexus/local/data/entity/MessageEntity.kt")
    assert "version = 1" in db
    assert "ConversationEntity::class" in db and "MessageEntity::class" in db
    assert "ForeignKey.CASCADE" in msg and 'Index("conversationId")' in msg

def test_model_boundary():
    provider = read("app/src/main/java/ai/nexus/local/model/ModelProvider.kt")
    mock = read("app/src/main/java/ai/nexus/local/model/MockModelProvider.kt")
    assert "interface ModelProvider" in provider
    assert "suspend fun generate" in provider
    assert "isMock = true" in mock

def test_task_rules():
    src = read("app/src/main/java/ai/nexus/local/domain/TaskStatus.kt")
    assert "WAITING_APPROVAL" in src and "SUCCEEDED" in src and "CANCELLED" in src
    assert "fun canTransition" in src

def test_sqlite_foreign_key_and_cascade():
    db = sqlite3.connect(":memory:")
    db.execute("PRAGMA foreign_keys=ON")
    db.executescript("""
      CREATE TABLE conversations(id TEXT PRIMARY KEY);
      CREATE TABLE messages(id TEXT PRIMARY KEY, conversationId TEXT NOT NULL,
        FOREIGN KEY(conversationId) REFERENCES conversations(id) ON DELETE CASCADE);
    """)
    db.execute("INSERT INTO conversations VALUES ('c1')")
    db.execute("INSERT INTO messages VALUES ('m1','c1')")
    assert db.execute("SELECT count(*) FROM messages").fetchone()[0] == 1
    db.execute("DELETE FROM conversations WHERE id='c1'")
    assert db.execute("SELECT count(*) FROM messages").fetchone()[0] == 0
    try:
        db.execute("INSERT INTO messages VALUES ('m2','missing')")
        raise AssertionError("Foreign key was not enforced")
    except sqlite3.IntegrityError:
        pass
    db.close()

tests = [test_files, test_offline_manifest, test_room_contract, test_model_boundary,
         test_task_rules, test_sqlite_foreign_key_and_cascade]
for test in tests:
    test()
    print("PASS:", test.__name__)
print(f"\n{len(tests)}/{len(tests)} checks passed.")
