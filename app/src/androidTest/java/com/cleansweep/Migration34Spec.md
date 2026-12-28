# Specifica test strumentato migrazione Room 3→4

Stato: **specifica, non eseguita**. In questo ambiente non c'è Java/Android
SDK, e nel progetto non è dichiarata la dipendenza `room-testing` né esiste
ancora lo schema `4.json` (va generato alla prima build con
`exportSchema=true`). Il contratto SQL è già coperto su JVM da
`app/src/test/java/com/cleansweep/p0/Migration34ContractTest.kt`; questa
specifica copre ciò che solo un DB vero può provare.

## Prerequisiti

1. Prima build verde: committare `app/schemas/.../4.json` generato da Room.
2. Aggiungere `androidTestImplementation("androidx.room:room-testing:<versione Room in uso>")`.
3. Esporre gli schemi come asset androidTest (`sourceSets` assets += schemas),
   come richiesto da `MigrationTestHelper`.

## Casi da implementare (MigrationTestHelper)

1. **v3 pulito → v4**: crea DB da schema `3.json`, `runMigrationsAndValidate`
   con `MIGRATION_3_4`; schema validato contro `4.json`, nessun crash.
2. **v3 con tabella orfana**: dopo la creazione v3, `CREATE TABLE
   similar_group_cache (...)` e `similar_groups (...)` a mano; dopo la
   migrazione entrambe assenti (`sqlite_master`).
3. **Summary legacy**: riga `scan_result_groups` con
   `groupType='UNSCANNABLE_SUMMARY'`; dopo la migrazione
   `SUMMARY_UNSCANNABLE`.
4. **Refs orfane e duplicate**: refs con `groupId` inesistente e due refs
   identiche `(groupId, mediaItemId)`; migrazione riesce (indice unico
   creato), resta una sola ref per coppia, orfane sparite.
5. **Dati utente intatti**: righe `similarity_denials` prima/dopo identiche.
6. **Indici presenti**: i 9 indici `index_*` di `MIGRATION_3_4` in
   `sqlite_master`, incluso l'unico su refs.
7. **Catena completa 1→4**: DB da `1.json`, migrazioni 1→2, 2→3, 3→4 in
   sequenza, validazione finale contro `4.json`.
8. **Apertura reale**: `Room.databaseBuilder` con le tre migrazioni su file
   DB v3 preesistente; DAO leggibili, nessuna `IllegalStateException` di
   identity hash.

## Criterio di completamento

`connectedDebugAndroidTest` verde su API 29 e sull'API target corrente,
con output allegato al changelog. Finché non gira, lo stato onesto è
"contratto SQL verificato su JVM, migrazione su DB vero non provata".
