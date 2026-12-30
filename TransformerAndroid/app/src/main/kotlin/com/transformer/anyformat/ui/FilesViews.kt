package com.transformer.anyformat.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import java.io.File

// STUBS (helper B): each goes into a file of its own, and this one goes away.
@Composable fun FolderScreen(folder: File) { Text("Folder ${folder.name}") }
@Composable fun PreviewScreen(file: File) { Text("Preview ${file.name}") }
/** Contents of the sheets; the frame around them is already there. */
@Composable fun ConvertSheet(files: List<File>, close: () -> Unit) { Text("Convert") }
@Composable fun MoveSheet(files: List<File>, close: () -> Unit) { Text("Move") }
@Composable fun LinkSheet(address: String, close: () -> Unit) { Text("Link") }
