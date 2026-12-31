import "dotenv/config";
import fs from "fs";
import path from "path";
import { fileURLToPath } from "url";
import { pool } from "./db.js";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const sqlPath = path.join(__dirname, "..", "sql", "schema.sql");
const sql = fs.readFileSync(sqlPath, "utf8");

await pool.query(sql);
console.log("Migrated library_tracks OK");
await pool.end();
